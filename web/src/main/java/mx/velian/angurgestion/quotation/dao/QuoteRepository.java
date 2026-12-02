package mx.velian.angurgestion.quotation.dao;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.model.QuoteDetail;
import mx.velian.angurgestion.quotation.model.QuoteProductOption;
import mx.velian.angurgestion.quotation.model.QuoteStatus;

public interface QuoteRepository {
    Optional<QuoteDetail> findById(long id, UserRole role, long userId);
    List<QuoteProductOption> findActiveProducts();
    Optional<QuoteProductOption> findActiveProduct(long id);
    long insertHeader(long sellerId, String observations, BigDecimal total, String recipient);
    void insertLine(long quoteId, long productId, String code, String name, long quantity,
                    BigDecimal unitPrice, BigDecimal subtotal, BigDecimal tax);
    int changePendingStatus(long id, QuoteStatus next, UserRole role, long userId);
    void markAcceptedAsSold(long id);
}
