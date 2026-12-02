package mx.velian.angurgestion.quotation.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.dao.QuoteRepository;
import mx.velian.angurgestion.quotation.dto.QuoteForm;
import mx.velian.angurgestion.quotation.model.QuoteDetail;
import mx.velian.angurgestion.quotation.model.QuoteLine;
import mx.velian.angurgestion.quotation.model.QuoteProductOption;
import mx.velian.angurgestion.quotation.model.QuoteStatus;
import mx.velian.angurgestion.quotation.service.QuoteService;
import mx.velian.angurgestion.audit.service.AuditTrail;
import mx.velian.angurgestion.sale.service.SaleService;

@Service
public class QuoteServiceImpl implements QuoteService {
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999.99");
    private final QuoteRepository quotes;
    private final SaleService sales;
    private final AuditTrail audit;

    public QuoteServiceImpl(QuoteRepository quotes, SaleService sales, AuditTrail audit) {
        this.quotes = quotes;
        this.sales = sales;
        this.audit = audit;
    }

    @Override
    public java.util.Optional<QuoteDetail> findById(long id, UserRole role, long userId) {
        return quotes.findById(id, role, userId);
    }

    @Override
    public List<QuoteProductOption> findActiveProducts() { return quotes.findActiveProducts(); }

    @Override
    @Transactional
    public long create(QuoteForm form, long sellerId, UserRole role) {
        requireSeller(role);
        String operationKey = "cotizacion:" + sellerId + ":" + form.getOperationKey();
        var existing = sales.findByOperationKey(operationKey);
        if (existing.isPresent()) return existing.get().quoteId();

        if (form.getItems() == null || form.getItems().isEmpty()) {
            throw new InvalidQuoteException("Agrega al menos un producto a la cotización.");
        }
        Set<Long> seenProducts = new HashSet<>();
        List<QuoteLine> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (var item : form.getItems()) {
            if (item == null || item.getProductId() == null || item.getQuantity() == null || item.getQuantity() < 1) {
                throw new InvalidQuoteException("Completa el producto y la cantidad en cada partida.");
            }
            if (!seenProducts.add(item.getProductId())) {
                throw new InvalidQuoteException("Cada producto debe aparecer una sola vez; ajusta su cantidad en esa partida.");
            }
            if (item.getQuantity() > 4_294_967_295L) {
                throw new InvalidQuoteException("La cantidad supera el máximo permitido.");
            }
            QuoteProductOption product = quotes.findActiveProduct(item.getProductId())
                    .orElseThrow(() -> new InvalidQuoteException("Uno de los productos ya no está activo."));
            BigDecimal subtotal = product.salePrice().multiply(BigDecimal.valueOf(item.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            ensureAmount(subtotal);
            BigDecimal tax = subtotal.multiply(BigDecimal.valueOf(IVA_RATE_PERCENT, 2))
                    .setScale(2, RoundingMode.HALF_UP);
            total = total.add(subtotal).add(tax);
            ensureAmount(total);
            lines.add(new QuoteLine(product.id(), product.code(), product.name(), item.getQuantity(),
                    product.salePrice(), subtotal, tax));
        }
        if (form.getObservations() != null && form.getObservations().length() > 1000) {
            throw new InvalidQuoteException("Las observaciones no pueden superar 1000 caracteres.");
        }
        long quoteId = quotes.insertHeader(sellerId, form.getObservations(), total, form.getRecipient());
        var sale = sales.registerQuote(quoteId, null, lines, operationKey, sellerId);
        if (sale.quoteId() != quoteId) {
            // A duplicate request won the race. Roll back this quote and open the original.
            throw new QuoteAlreadyIssuedException(sale.quoteId());
        }
        for (QuoteLine line : lines) {
            quotes.insertLine(quoteId, line.productId(), line.code(), line.productName(), line.quantity(),
                    line.unitPrice(), line.subtotal(), line.tax());
        }
        audit.record(sellerId,"COTIZACION",Long.toString(quoteId),"CREAR","Se creó la cotización #"+quoteId+" con "+lines.size()+" productos por un total de $"+total+".");
        return quoteId;
    }

    @Override
    @Transactional
    public long registerAcceptedSale(long id, UserRole role, long userId) {
        requireSeller(role);
        var quote = quotes.findById(id, role, userId).orElseThrow(() -> new QuoteNotFoundException(id));
        if (quote.saleId() != null) return quote.saleId();
        if (quote.status() != QuoteStatus.ACEPTADA) {
            throw new InvalidQuoteException("La cotización anterior debe estar aceptada para registrar su venta.");
        }
        quotes.markAcceptedAsSold(id);
        return sales.registerQuote(id, quote.clientId(), quote.lines(), "cotizacion-anterior:" + id, userId).id();
    }

    @Override
    @Transactional
    public void updateStatus(long id, QuoteStatus next, UserRole role, long userId) {
        requireSeller(role);
        if (next != QuoteStatus.ACEPTADA && next != QuoteStatus.RECHAZADA) {
            throw new IllegalArgumentException("Solo se puede aceptar o rechazar una cotización pendiente.");
        }
        int changed=quotes.changePendingStatus(id, next, role, userId);
        if (changed == 0
                && quotes.findById(id, role, userId).isEmpty()) {
            throw new QuoteNotFoundException(id);
        } else if (quotes.findById(id, role, userId).map(QuoteDetail::status).orElse(null) != next) {
            throw new IllegalStateException("La cotización ya no está pendiente y no se puede cambiar su estado.");
        }
        if(changed>0)audit.record(userId,"COTIZACION",Long.toString(id),"CAMBIAR_ESTADO","La cotización #"+id+" cambió a "+next+".");
    }

    private static void requireSeller(UserRole role) {
        if (role != UserRole.ADMINISTRADOR && role != UserRole.VENDEDOR) {
            throw new IllegalStateException("Tu perfil solo puede consultar cotizaciones.");
        }
    }

    private static void ensureAmount(BigDecimal amount) {
        if (amount.signum() < 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new InvalidQuoteException("El importe supera el límite admitido.");
        }
    }
}
