package mx.velian.angurgestion.quotation.controller;

import java.util.UUID;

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
import mx.velian.angurgestion.quotation.dto.QuoteForm;
import mx.velian.angurgestion.quotation.model.QuoteStatus;
import mx.velian.angurgestion.quotation.service.QuoteService;
import mx.velian.angurgestion.quotation.service.impl.InvalidQuoteException;
import mx.velian.angurgestion.quotation.service.impl.QuoteAlreadyIssuedException;
import mx.velian.angurgestion.quotation.service.impl.QuoteNotFoundException;
import mx.velian.angurgestion.sale.service.impl.InsufficientSaleStockException;
import mx.velian.angurgestion.sale.service.impl.InvalidSaleException;

@Controller
@RequestMapping("/cotizaciones")
public class QuoteController {
    private final QuoteService quotes;

    public QuoteController(QuoteService quotes) { this.quotes = quotes; }

    @GetMapping
    public String index() {
        return "redirect:/ventas";
    }

    @GetMapping("/nueva")
    public String createForm(Authentication authentication, Model model) {
        QuoteForm form = new QuoteForm();
        form.setOperationKey(UUID.randomUUID().toString());
        prepareForm(model, form, authentication);
        return "quotations/form";
    }

    @PostMapping("/nueva")
    public String create(@Valid @ModelAttribute("form") QuoteForm form, BindingResult bindingResult,
                         Authentication authentication, Model model, RedirectAttributes redirectAttributes,
                         @RequestParam(defaultValue = "guardar") String accion) {
        if (bindingResult.hasErrors()) {
            if (bindingResult.hasFieldErrors("operationKey")) {
                model.addAttribute("errorMessage", "Vuelve a abrir el formulario para emitir la cotización.");
            } else {
                model.addAttribute("errorMessage", "Revisa los productos, las cantidades y las observaciones.");
            }
            prepareForm(model, form, authentication);
            return "quotations/form";
        }
        UserContext user = context(authentication);
        try {
            long id = quotes.create(form, user.id(), user.role());
            if ("imprimir".equals(accion)) return "redirect:/cotizaciones/" + id + "/imprimir?auto=1";
            redirectAttributes.addFlashAttribute("successMessage", "Cotización #" + id + " emitida y venta registrada.");
            redirectAttributes.addFlashAttribute("issuedQuoteId", id);
            return "redirect:/ventas";
        } catch (QuoteAlreadyIssuedException exception) {
            if ("imprimir".equals(accion)) return "redirect:/cotizaciones/" + exception.getQuoteId() + "/imprimir?auto=1";
            redirectAttributes.addFlashAttribute("issuedQuoteId", exception.getQuoteId());
            return "redirect:/ventas";
        } catch (InvalidQuoteException | InvalidSaleException | InsufficientSaleStockException exception) {
            model.addAttribute("errorMessage", exception.getMessage());
        } catch (DataAccessException exception) {
            model.addAttribute("errorMessage", "No se pudo registrar la operación. Inténtalo de nuevo.");
        }
        prepareForm(model, form, authentication);
        return "quotations/form";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable long id, Authentication authentication, Model model, RedirectAttributes redirectAttributes) {
        return showDetail(id, authentication, model, redirectAttributes, false);
    }

    @GetMapping("/{id}/imprimir")
    public String print(@PathVariable long id, Authentication authentication, Model model, RedirectAttributes redirectAttributes) {
        return showDetail(id, authentication, model, redirectAttributes, true);
    }

    @PostMapping("/{id}/aceptar")
    public String accept(@PathVariable long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        return updateStatus(id, QuoteStatus.ACEPTADA, authentication, redirectAttributes);
    }

    @PostMapping("/{id}/rechazar")
    public String reject(@PathVariable long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        return updateStatus(id, QuoteStatus.RECHAZADA, authentication, redirectAttributes);
    }

    @PostMapping("/{id}/registrar-venta")
    public String registerAcceptedSale(@PathVariable long id, Authentication authentication, RedirectAttributes flash) {
        UserContext user = context(authentication);
        try {
            long saleId = quotes.registerAcceptedSale(id, user.role(), user.id());
            flash.addFlashAttribute("successMessage", "Venta #" + saleId + " registrada.");
            return "redirect:/ventas/" + saleId;
        } catch (QuoteNotFoundException | InvalidQuoteException | InsufficientSaleStockException
                 | InvalidSaleException | IllegalStateException exception) {
            flash.addFlashAttribute("errorMessage", exception.getMessage());
        } catch (DataAccessException exception) {
            flash.addFlashAttribute("errorMessage", "No se pudo registrar la venta. Inténtalo de nuevo.");
        }
        return "redirect:/cotizaciones/" + id;
    }

    private String updateStatus(long id, QuoteStatus next, Authentication authentication, RedirectAttributes redirectAttributes) {
        UserContext user = context(authentication);
        try {
            quotes.updateStatus(id, next, user.role(), user.id());
            redirectAttributes.addFlashAttribute("successMessage", next == QuoteStatus.ACEPTADA
                    ? "La cotización fue aceptada." : "La cotización fue rechazada.");
        } catch (QuoteNotFoundException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", "No se encontró la cotización o no tienes acceso a ella.");
        } catch (IllegalStateException exception) {
            redirectAttributes.addFlashAttribute("errorMessage", exception.getMessage());
        }
        return "redirect:/cotizaciones/" + id;
    }

    private String showDetail(long id, Authentication authentication, Model model,
                              RedirectAttributes redirectAttributes, boolean print) {
        UserContext user = context(authentication);
        var quote = quotes.findById(id, user.role(), user.id());
        if (quote.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No se encontró la cotización o no tienes acceso a ella.");
            return "redirect:/cotizaciones";
        }
        model.addAttribute("quote", quote.get());
        model.addAttribute("canCreateQuote", canCreate(user.role()));
        model.addAttribute("canChangeStatus", canCreate(user.role()) && quote.get().saleId() == null
                && quote.get().status() == QuoteStatus.PENDIENTE);
        model.addAttribute("pageTitle", "Cotización #" + id);
        model.addAttribute("activePage", "ventas");
        return print ? "quotations/print" : "quotations/detail";
    }

    private void prepareForm(Model model, QuoteForm form, Authentication authentication) {
        model.addAttribute("form", form);
        model.addAttribute("products", quotes.findActiveProducts());
        model.addAttribute("ivaRatePercent", QuoteService.IVA_RATE_PERCENT);
        model.addAttribute("pageTitle", "Nueva cotización");
        model.addAttribute("activePage", "ventas");
        model.addAttribute("canCreateQuote", canCreate(context(authentication).role()));
    }

    private static boolean canCreate(UserRole role) {
        return role == UserRole.ADMINISTRADOR || role == UserRole.VENDEDOR;
    }

    private static UserContext context(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AngurUserDetails user) {
            return new UserContext(user.getId(), user.getRole());
        }
        throw new IllegalStateException("Se requiere una sesión autenticada.");
    }

    private record UserContext(long id, UserRole role) {}
}
