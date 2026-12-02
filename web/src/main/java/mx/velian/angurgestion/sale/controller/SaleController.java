package mx.velian.angurgestion.sale.controller;

import java.util.LinkedHashMap;
import java.util.Optional;

import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import mx.velian.angurgestion.auth.model.AngurUserDetails;
import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.dto.QuoteLineForm;
import mx.velian.angurgestion.quotation.model.QuoteProductOption;
import mx.velian.angurgestion.quotation.service.QuoteService;
import mx.velian.angurgestion.sale.dto.SaleEditForm;
import mx.velian.angurgestion.sale.model.SaleDetail;
import mx.velian.angurgestion.sale.model.SaleStatus;
import mx.velian.angurgestion.sale.service.SaleService;
import mx.velian.angurgestion.sale.service.impl.InsufficientSaleStockException;
import mx.velian.angurgestion.sale.service.impl.InvalidSaleException;

@Controller
@RequestMapping("/ventas")
public class SaleController {
    private final SaleService sales;
    private final QuoteService quotes;

    public SaleController(SaleService sales, QuoteService quotes) {
        this.sales = sales;
        this.quotes = quotes;
    }

    @GetMapping
    public String index(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "REGISTRADA") String estado,
                        Authentication authentication, Model model) {
        UserContext user = context(authentication);
        model.addAttribute("sales", sales.findAll(q, estado, user.role(), user.id()));
        model.addAttribute("search", q);
        model.addAttribute("statusFilter", estado);
        model.addAttribute("pageTitle", "Ventas");
        model.addAttribute("activePage", "ventas");
        model.addAttribute("canManageSales", canManage(user.role()));
        return "sales/list";
    }

    @GetMapping("/nueva")
    public String form() {
        return "redirect:/cotizaciones/nueva";
    }

    @GetMapping("/nueva/cotizacion/{quoteId}")
    public String fromQuote(@PathVariable long quoteId) {
        return "redirect:/cotizaciones/" + quoteId;
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id, Authentication auth, Model model, RedirectAttributes flash) {
        UserContext user = context(auth);
        var sale = sales.findById(id, user.role(), user.id());
        if (sale.isEmpty()) {
            flash.addFlashAttribute("errorMessage", "No se encontró la venta o no tienes acceso.");
            return "redirect:/ventas";
        }
        model.addAttribute("sale", sale.get());
        model.addAttribute("showCosts", user.role() == UserRole.ADMINISTRADOR || user.role() == UserRole.SUPERVISOR_VENTAS);
        model.addAttribute("pageTitle", "Venta #" + id); model.addAttribute("activePage", "ventas");
        return "sales/detail";
    }

    @GetMapping("/{id}/modificar")
    public String edit(@PathVariable long id, Authentication authentication, Model model, RedirectAttributes flash) {
        var sale = editableSale(id, authentication);
        if (sale.isEmpty()) return unavailable(flash);
        var form = new SaleEditForm();
        form.setVersion(sale.get().editVersion());
        for (var line : sale.get().lines()) {
            if (line.productId() == null) continue;
            var item = new QuoteLineForm();
            item.setProductId(line.productId());
            item.setQuantity(line.quantity());
            form.getItems().add(item);
        }
        model.addAttribute("form", form);
        prepareEdit(model, sale.get());
        return "sales/edit";
    }

    @PostMapping("/{id}/modificar")
    public String update(@PathVariable long id, @Valid @ModelAttribute("form") SaleEditForm form,
                         BindingResult errors, Authentication authentication, Model model, RedirectAttributes flash) {
        UserContext user = context(authentication);
        if (!canManage(user.role())) return unavailable(flash);
        if (!errors.hasErrors()) {
            try {
                sales.update(id, form, user.id(), user.role());
                flash.addFlashAttribute("successMessage", "Venta #" + id + " modificada.");
                return "redirect:/ventas";
            } catch (InvalidSaleException | InsufficientSaleStockException exception) {
                model.addAttribute("errorMessage", exception.getMessage());
            } catch (DataAccessException exception) {
                model.addAttribute("errorMessage", "No se pudo modificar la venta. Inténtalo otra vez.");
            }
        } else {
            model.addAttribute("errorMessage", "Revisa los productos y las cantidades.");
        }
        var sale = editableSale(id, authentication);
        if (sale.isEmpty()) return unavailable(flash);
        prepareEdit(model, sale.get());
        return "sales/edit";
    }

    @GetMapping("/{id}/eliminar")
    public String confirmCancel(@PathVariable long id, Authentication authentication, Model model, RedirectAttributes flash) {
        var sale = editableSale(id, authentication);
        if (sale.isEmpty()) return unavailable(flash);
        prepareSalePage(model, sale.get(), "Eliminar venta #");
        return "sales/delete";
    }

    @PostMapping("/{id}/eliminar")
    public String cancel(@PathVariable long id, @RequestParam String version,
                         Authentication authentication, RedirectAttributes flash) {
        UserContext user = context(authentication);
        if (!canManage(user.role())) return unavailable(flash);
        try {
            sales.cancel(id, version, user.id(), user.role());
            flash.addFlashAttribute("successMessage", "Venta #" + id + " eliminada del listado de ventas registradas.");
            return "redirect:/ventas";
        } catch (InvalidSaleException exception) {
            flash.addFlashAttribute("errorMessage", exception.getMessage());
        } catch (DataAccessException exception) {
            flash.addFlashAttribute("errorMessage", "No se pudo eliminar la venta. Inténtalo otra vez.");
        }
        return "redirect:/ventas/" + id + "/eliminar";
    }

    private void prepareEdit(Model model, SaleDetail sale) {
        var products = new LinkedHashMap<Long, QuoteProductOption>();
        for (var product : quotes.findActiveProducts()) products.put(product.id(), product);
        for (var line : sale.lines()) {
            if (line.productId() != null) {
                products.put(line.productId(), new QuoteProductOption(
                        line.productId(), line.code(), line.productName(), line.unitPrice()));
            }
        }
        model.addAttribute("products", products.values());
        prepareSalePage(model, sale, "Modificar venta #");
    }

    private static void prepareSalePage(Model model, SaleDetail sale, String title) {
        model.addAttribute("sale", sale);
        model.addAttribute("pageTitle", title + sale.id());
        model.addAttribute("activePage", "ventas");
    }

    private Optional<SaleDetail> editableSale(long id, Authentication authentication) {
        UserContext user = context(authentication);
        if (!canManage(user.role())) return Optional.empty();
        return sales.findById(id, user.role(), user.id()).filter(sale -> sale.status() == SaleStatus.REGISTRADA);
    }

    private static String unavailable(RedirectAttributes flash) {
        flash.addFlashAttribute("errorMessage", "La venta no está disponible para cambios.");
        return "redirect:/ventas";
    }

    private static boolean canManage(UserRole role) {
        return role == UserRole.ADMINISTRADOR || role == UserRole.VENDEDOR;
    }

    private static UserContext context(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof AngurUserDetails user) return new UserContext(user.getId(), user.getRole());
        throw new IllegalStateException("Se requiere una sesión autenticada.");
    }
    private record UserContext(long id, UserRole role) {}
}
