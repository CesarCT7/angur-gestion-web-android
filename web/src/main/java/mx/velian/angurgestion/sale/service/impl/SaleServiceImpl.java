package mx.velian.angurgestion.sale.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.inventory.dao.InventoryRepository;
import mx.velian.angurgestion.inventory.model.InventoryItem;
import mx.velian.angurgestion.inventory.model.MovementType;
import mx.velian.angurgestion.quotation.model.QuoteLine;
import mx.velian.angurgestion.quotation.service.QuoteService;
import mx.velian.angurgestion.sale.dao.SaleRepository;
import mx.velian.angurgestion.sale.dto.SaleEditForm;
import mx.velian.angurgestion.sale.model.SaleDetail;
import mx.velian.angurgestion.sale.model.SaleLine;
import mx.velian.angurgestion.sale.model.SaleOperation;
import mx.velian.angurgestion.sale.model.SaleStatus;
import mx.velian.angurgestion.sale.model.SaleSummary;
import mx.velian.angurgestion.sale.service.SaleService;
import mx.velian.angurgestion.audit.service.AuditTrail;

@Service
public class SaleServiceImpl implements SaleService {
    private static final long MAX_STOCK = 4_294_967_295L;
    private static final BigDecimal MAX_TOTAL = new BigDecimal("99999999999.99");
    private static final BigDecimal IVA_RATE = BigDecimal.valueOf(QuoteService.IVA_RATE_PERCENT, 2);
    private final SaleRepository sales;
    private final InventoryRepository inventory;
    private final AuditTrail audit;

    public SaleServiceImpl(SaleRepository sales, InventoryRepository inventory, AuditTrail audit) {
        this.sales = sales;
        this.inventory = inventory;
        this.audit = audit;
    }

    @Override
    public List<SaleSummary> findAll(String search, String status, UserRole role, long userId) {
        SaleStatus parsed = null;
        if (status != null && !status.isBlank()) {
            try { parsed = SaleStatus.valueOf(status); } catch (IllegalArgumentException ignored) { parsed = null; }
        }
        return sales.findAll(search, parsed, role, userId);
    }

    @Override public Optional<SaleDetail> findById(long id, UserRole role, long userId) {
        return sales.findById(id, role, userId);
    }
    @Override
    public Optional<SaleOperation> findByOperationKey(String key) {
        return sales.findByOperationKey(key);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public SaleOperation registerQuote(long quoteId, Long clientId, List<QuoteLine> lines, String key, long sellerId) {
        if (lines.isEmpty()) throw new InvalidSaleException("La venta debe incluir productos.");
        if (lines.stream().anyMatch(line -> line.productId() == null)) {
            throw new InvalidSaleException("Un producto de la cotización ya no está disponible.");
        }
        List<QuoteLine> ordered = lines.stream().sorted(Comparator.comparingLong(QuoteLine::productId)).toList();
        BigDecimal total = BigDecimal.ZERO;
        for (QuoteLine line : ordered) {
            total = total.add(line.subtotal());
            if (line.tax() != null) total = total.add(line.tax());
        }
        validateTotal(total);

        long saleId;
        try {
            saleId = sales.insertHeader(clientId, quoteId, sellerId, key, total);
        } catch (DuplicateKeyException collision) {
            return sales.findCommittedByOperationKey(key)
                    .or(() -> sales.findCommittedByQuoteId(quoteId))
                    .orElseThrow(() -> collision);
        }

        List<InventoryItem> locked = new ArrayList<>();
        for (QuoteLine line : ordered) {
            InventoryItem item = inventory.lockActiveItem(line.productId())
                    .orElseThrow(() -> new InvalidSaleException("Un producto dejó de estar disponible en inventario."));
            if (item.stock() < line.quantity()) {
                throw new InsufficientSaleStockException(item.name(), item.stock());
            }
            locked.add(item);
        }
        for (int i = 0; i < ordered.size(); i++) {
            QuoteLine line = ordered.get(i);
            InventoryItem item = locked.get(i);
            long resultingStock = item.stock() - line.quantity();
            sales.insertLine(saleId, item.id(), line.code(), line.productName(), line.quantity(), line.unitPrice(),
                    item.cost(), line.subtotal(), line.tax());
            inventory.updateStock(item.id(), resultingStock);
            sales.insertMovement(saleId, item.id(), item.code(), item.name(), sellerId, MovementType.SALIDA,
                    line.quantity(), resultingStock, "Venta #" + saleId, key + ":" + item.id());
        }
        audit.record(sellerId,"VENTA",Long.toString(saleId),"REGISTRAR","Se registró la venta #"+saleId+" con "+ordered.size()+" productos por un total de $"+total+".");
        return new SaleOperation(saleId, sellerId, clientId, quoteId, total);
    }

    @Override
    @Transactional
    public void update(long id, SaleEditForm form, long userId, UserRole role) {
        SaleDetail sale = lockManageableSale(id, userId, role);
        if (sale.status() == SaleStatus.CANCELADA) {
            throw new InvalidSaleException("La venta ya está cancelada.");
        }
        validateVersion(sale, form.getVersion());

        Map<Long, SaleLine> original = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        boolean retainsDeletedProduct = false;
        for (SaleLine line : sale.lines()) {
            if (line.productId() == null) {
                total = total.add(lineTotal(line));
                retainsDeletedProduct = true;
            } else {
                original.put(line.productId(), line);
            }
        }

        Map<Long, Long> desired = new HashMap<>();
        for (var item : form.getItems()) {
            if (item == null || item.getProductId() == null || item.getQuantity() == null
                    || item.getQuantity() < 1 || item.getQuantity() > MAX_STOCK) {
                throw new InvalidSaleException("Selecciona un producto y una cantidad válida en cada partida.");
            }
            if (desired.putIfAbsent(item.getProductId(), item.getQuantity()) != null) {
                throw new InvalidSaleException("Cada producto debe aparecer una sola vez.");
            }
        }
        if (desired.isEmpty() && !retainsDeletedProduct) {
            throw new InvalidSaleException("La venta debe incluir al menos un producto.");
        }

        boolean taxable = sale.tax() != null;
        String key = "editar-venta:" + UUID.randomUUID();
        TreeSet<Long> productIds = new TreeSet<>(original.keySet());
        productIds.addAll(desired.keySet());
        boolean changed = false;
        for (long productId : productIds) {
            SaleLine previous = original.get(productId);
            long quantity = desired.getOrDefault(productId, 0L);
            long delta = quantity - (previous == null ? 0 : previous.quantity());
            if (delta == 0) {
                total = total.add(lineTotal(previous));
                continue;
            }
            changed = true;
            InventoryItem item = adjustStock(id, productId, delta, userId, "Modificación de venta #" + id, key);
            if (quantity == 0) {
                sales.deleteLine(id, productId);
                continue;
            }
            BigDecimal price = previous == null ? item.salePrice() : previous.unitPrice();
            BigDecimal subtotal = price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
            boolean taxableLine = previous == null ? taxable : previous.tax() != null;
            BigDecimal tax = taxableLine ? subtotal.multiply(IVA_RATE).setScale(2, RoundingMode.HALF_UP) : null;
            total = total.add(subtotal).add(tax == null ? BigDecimal.ZERO : tax);
            validateTotal(total);
            if (previous == null) {
                sales.insertLine(id, productId, item.code(), item.name(), quantity, price, item.cost(), subtotal, tax);
            } else {
                sales.updateLine(id, productId, quantity, subtotal, tax);
            }
        }
        if (changed) {
            validateTotal(total);
            sales.updateTotal(id, total);
            audit.record(userId, "VENTA", Long.toString(id), "MODIFICAR",
                    "Se modificó la venta #" + id + ". Total de $" + sale.total() + " a $" + total + ".");
        }
    }

    @Override
    @Transactional
    public void cancel(long id, String version, long userId, UserRole role) {
        SaleDetail sale = lockManageableSale(id, userId, role);
        if (sale.status() == SaleStatus.CANCELADA) return;
        validateVersion(sale, version);
        String reason = "Cancelación de venta #" + id;
        String key = "cancelar-venta:" + id;
        var lines = sale.lines().stream().filter(line -> line.productId() != null)
                .sorted(Comparator.comparingLong(SaleLine::productId)).toList();
        for (SaleLine line : lines) {
            adjustStock(id, line.productId(), -line.quantity(), userId, reason, key);
        }
        sales.cancel(id);
        audit.record(userId, "VENTA", Long.toString(id), "CANCELAR", "Se canceló la venta #" + id + ".");
    }

    private SaleDetail lockManageableSale(long id, long userId, UserRole role) {
        if (role != UserRole.ADMINISTRADOR && role != UserRole.VENDEDOR) {
            throw new InvalidSaleException("Tu perfil solo puede consultar ventas.");
        }
        return sales.lockById(id, role, userId)
                .orElseThrow(() -> new InvalidSaleException("No se encontró la venta."));
    }

    private InventoryItem adjustStock(long saleId, long productId, long delta, long userId, String reason, String key) {
        var locked = delta > 0 ? inventory.lockActiveItem(productId) : inventory.lockItem(productId);
        InventoryItem item = locked.orElseThrow(
                () -> new InvalidSaleException("Un producto de la venta dejó de estar disponible. Revisa sus partidas."));
        if (delta > item.stock()) throw new InsufficientSaleStockException(item.name(), item.stock());
        long resultingStock = item.stock() - delta;
        if (resultingStock > MAX_STOCK) {
            throw new InvalidSaleException("La devolución supera el límite de existencias de " + item.name() + ".");
        }
        inventory.updateStock(productId, resultingStock);
        MovementType type = delta > 0 ? MovementType.SALIDA : MovementType.ENTRADA;
        sales.insertMovement(saleId, productId, item.code(), item.name(), userId, type, Math.abs(delta),
                resultingStock, reason, key + ":" + productId);
        return item;
    }

    private static BigDecimal lineTotal(SaleLine line) {
        return line.tax() == null ? line.subtotal() : line.subtotal().add(line.tax());
    }

    private static void validateTotal(BigDecimal total) {
        if (total.signum() < 0 || total.compareTo(MAX_TOTAL) > 0) {
            throw new InvalidSaleException("El total de la venta excede el límite permitido.");
        }
    }

    private static void validateVersion(SaleDetail sale, String version) {
        if (!sale.editVersion().equals(version)) {
            throw new InvalidSaleException("La venta cambió. Vuelve a abrirla para revisar sus datos actuales.");
        }
    }
}
