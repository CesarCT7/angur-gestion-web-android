package mx.velian.angur;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.print.PrintManager;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;

public final class AngurActivity extends Activity {
    private final String server = serverOrigin();

    private static String serverOrigin() {
        String origin = BuildConfig.SERVIDOR;
        if (BuildConfig.DEBUG && origin.equals("http://10.0.2.2:18082")
                && !Build.HARDWARE.contains("ranchu") && !Build.HARDWARE.contains("goldfish"))
            return "http://127.0.0.1:18082";
        return origin;
    }
    private WebView web;
    private ProgressBar progress;
    private LinearLayout notice;
    private String pendingCsv;
    private boolean failed;
    private static final int SAVE_CSV = 21;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(24,61,60));
        root.setOnApplyWindowInsetsListener((v,i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        setContentView(root);
        web = new WebView(this);
        root.addView(web);
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        root.addView(progress,new FrameLayout.LayoutParams(-1,dp(4),Gravity.TOP));
        notice = new LinearLayout(this);
        notice.setOrientation(LinearLayout.VERTICAL);
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(dp(24),dp(24),dp(24),dp(24));
        notice.setBackgroundColor(Color.WHITE);
        root.addView(notice);
        notice.setVisibility(View.GONE);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSaveFormData(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view,int value) {
                progress.setProgress(value);
                progress.setVisibility(value < 100 && !failed ? View.VISIBLE : View.GONE);
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req) {
                Uri uri=req.getUrl();
                if (!trusted(uri)) return true;
                if (!req.isForMainFrame()) return false;
                if ("/reportes/exportar.csv".equals(uri.getPath())) {
                    chooseCsv(uri);
                    return true;
                }
                Uri current=Uri.parse(view.getUrl()==null ? "" : view.getUrl());
                if ("/android-imprimir".equals(uri.getPath()) && trusted(current) && printPage(current)) {
                    ((PrintManager)getSystemService(PRINT_SERVICE)).print("Cotización Angur",
                            web.createPrintDocumentAdapter("Cotización Angur"),null);
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon) {
                failed=false;
                notice.setVisibility(View.GONE);
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest req,WebResourceError error) {
                if(req.isForMainFrame()) disconnected();
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest req,WebResourceResponse response) {
                if(req.isForMainFrame() && response.getStatusCode()>=500) disconnected();
            }
            @Override public void onPageFinished(WebView view,String url) {
                Uri uri=Uri.parse(url);
                if(failed || !trusted(uri)) return;
                if("/login".equals(uri.getPath())) web.clearHistory();
                if(printPage(uri)) web.evaluateJavascript(
                    "document.querySelectorAll('[onclick]').forEach(b=>{if(b.getAttribute('onclick').includes('window.print')) b.onclick=()=>location.assign('/android-imprimir?folio='+location.pathname.split('/')[2])})",null);
            }
        });
        web.setDownloadListener((url,agent,disposition,mime,size)->{
            Uri uri=Uri.parse(url);
            if(trusted(uri) && "/reportes/exportar.csv".equals(uri.getPath())) chooseCsv(uri);
        });
        if(server.isEmpty()) message("Configura la dirección HTTPS del servidor en el proyecto Android.",false);
        else web.loadUrl(server+"/login");
    }
    private boolean trusted(Uri uri) {
        Uri origin=Uri.parse(server);
        return !server.isEmpty() && origin.getScheme().equals(uri.getScheme())
                && origin.getEncodedAuthority().equalsIgnoreCase(uri.getEncodedAuthority());
    }
    private boolean printPage(Uri uri) {
        return uri.getPath()!=null && uri.getPath().matches("/cotizaciones/[0-9]+/imprimir");
    }
    private void disconnected() {
        failed=true;
        message("No se pudo cargar Angur Gestión. Si acabas de enviar una operación, consulta su historial al volver.",true);
    }
    private void message(String text,boolean reconnect) {
        progress.setVisibility(View.GONE);
        notice.removeAllViews();
        TextView label=new TextView(this);
        label.setText(text); label.setTextSize(18); label.setGravity(Gravity.CENTER);
        notice.addView(label);
        if(reconnect) {
            Button button=new Button(this); button.setText("Volver a conectar");
            button.setOnClickListener(v->web.loadUrl(server+"/"));
            notice.addView(button);
        }
        notice.setVisibility(View.VISIBLE);
    }
    private void chooseCsv(Uri uri) {
        if(pendingCsv!=null) return;
        pendingCsv=uri.toString();
        Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv").putExtra(Intent.EXTRA_TITLE,"angur-reporte.csv");
        startActivityForResult(pick,SAVE_CSV);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=SAVE_CSV) return;
        String source=pendingCsv; pendingCsv=null;
        if(result!=RESULT_OK || data==null || data.getData()==null || source==null) return;
        Uri dest=data.getData();
        String cookie=CookieManager.getInstance().getCookie(source);
        new Thread(()->saveCsv(source,cookie,dest)).start();
    }
    private void saveCsv(String source,String cookie,Uri dest) {
        HttpURLConnection connection=null;
        try {
            connection=(HttpURLConnection)new URL(source).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000); connection.setReadTimeout(20000);
            if(cookie!=null) connection.setRequestProperty("Cookie",cookie);
            String type=connection.getContentType();
            if(connection.getResponseCode()!=200 || type==null || !type.startsWith("text/csv"))
                throw new IOException();
            try(InputStream in=connection.getInputStream(); OutputStream out=getContentResolver().openOutputStream(dest,"wt")) {
                if(out==null) throw new IOException();
                byte[] buffer=new byte[8192]; int n;
                while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
            }
            toast("Reporte guardado");
        } catch(IOException | SecurityException ex) {toast("No se completó la descarga. Revisa la conexión y tu sesión.");}
        finally {if(connection!=null) connection.disconnect();}
    }
    private void toast(String text){runOnUiThread(()->Toast.makeText(this,text,Toast.LENGTH_LONG).show());}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onBackPressed() {
        if (!failed && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
