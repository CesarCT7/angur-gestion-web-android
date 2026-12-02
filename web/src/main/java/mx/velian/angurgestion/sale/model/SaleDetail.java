package mx.velian.angurgestion.sale.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record SaleDetail(long id, Long clientId, String clientName, long sellerId,
                         String sellerName, Long quoteId, String date, SaleStatus status,
                         BigDecimal total, List<SaleLine> lines, String observations) {
    public String editVersion() {
        return UUID.nameUUIDFromBytes(lines.toString().getBytes(StandardCharsets.UTF_8)).toString();
    }

    public BigDecimal tax() {
        return lines.stream().map(SaleLine::tax).filter(Objects::nonNull)
                .reduce(BigDecimal::add).orElse(null);
    }
}
