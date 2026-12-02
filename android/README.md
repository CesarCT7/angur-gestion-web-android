# Angur Gestión para Android

Cliente Android del sistema administrativo de Angur Display. La aplicación abre las vistas móviles del servidor Spring Boot en una WebView y utiliza la sesión de Spring Security. El servidor registra los cambios en la misma base MySQL que la web. Una venta, una entrada de almacén o un cambio de precio quedan disponibles en ambos dispositivos.

## Abrir en Android Studio

1. En Android Studio selecciona **Open** y abre la carpeta que contiene `settings.gradle`. El proyecto usa Java, Android Gradle Plugin 9.0.1, Gradle 9.1.0 y Android SDK 36. Usa el JDK integrado de Android Studio.
2. Arranca la versión administrativa de Angur Gestión en la computadora. En esta instalación escucha en `http://localhost:18082`. Si lo vuelves a instalar, configura primero MySQL y sigue el README del servidor web incluido en este paquete.
3. Selecciona el emulador Pixel 7 y ejecuta **Run › app**. La compilación de desarrollo utiliza `http://10.0.2.2:18082`, dirección que el emulador Android reserva para acceder al equipo anfitrión. Inicia sesión con tu cuenta administradora. En una instalación nueva puedes crear la primera cuenta desde la pantalla de acceso.

## Conectar un teléfono

Para usar esta compilación en un teléfono por USB, activa la depuración USB, conecta el dispositivo, autoriza tu computadora y ejecuta `adb -d reverse tcp:18082 tcp:18082` desde platform-tools del SDK. Abre el APK de desarrollo con el servidor activo en la computadora y conserva el cable conectado. En un dispositivo físico la app usa el túnel local. Puedes repetir el comando al reconectar.

Para usar la app por red, necesitas Android 8.0 o posterior y una dirección HTTPS del servidor accesible desde el teléfono, con un certificado válido. Configura en `gradle.properties` la propiedad `angurServidor=https://tu-dominio` con el dominio real y vuelve a compilar. La compilación de producción requiere configurar ese destino para poder iniciar sesión. Configura en Spring `AUTH_BASE_URL` con ese mismo origen y activa las cookies seguras. Para enviar invitaciones y enlaces de recuperación también se necesita SMTP en el servidor. Los enlaces recibidos por correo se abren en el navegador del dispositivo.

## Operación

- Acceso exclusivo para administradores, recuperación y aprobación de cuentas según la configuración del servidor.
- Productos con código automático, entradas y salidas de inventario, cotizaciones con nombre opcional o código automático y ventas.
- Historial y reportes con los filtros de la versión final. Al exportar el CSV, Android permite elegir dónde guardarlo. En la vista de impresión de una cotización puedes imprimir o guardar un PDF mediante el servicio de impresión de Android.
- La sesión y las reglas comerciales se validan en el servidor. Se requiere conexión para operar. Si la conexión se interrumpe durante un registro, vuelve a conectar y revisa el historial antes de repetirlo.
- El proyecto Android no requiere importar tablas ni configurar credenciales de MySQL. En el APK solo se configura el origen del servidor.

## Compilar

En Windows ejecuta `gradlew.bat assembleDebug` desde esta carpeta. El APK se genera en `app/build/outputs/apk/debug/`. La compilación de desarrollo admite HTTP únicamente para el host especial del emulador y el túnel local USB. Para distribución con un servidor HTTPS configura `angurServidor` y genera un APK firmado con tu clave en Android Studio.
