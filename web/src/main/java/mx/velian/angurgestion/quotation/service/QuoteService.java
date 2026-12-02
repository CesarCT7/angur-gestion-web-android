package mx.velian.angurgestion.quotation.service;

import java.util.List;
import java.util.Optional;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.dto.QuoteForm;
import mx.velian.angurgestion.quotation.model.QuoteDetail;
import mx.velian.angurgestion.quotation.model.QuoteProductOption;
import mx.velian.angurgestion.quotation.model.QuoteStatus;

public interface QuoteService {
    int IVA_RATE_PERCENT = 16;

    Optional<QuoteDetail> findById(long id, UserRole role, long userId);
    List<QuoteProductOption> findActiveProducts();
    long create(QuoteForm form, long sellerId, UserRole role);
    long registerAcceptedSale(long id, UserRole role, long userId);
    void updateStatus(long id, QuoteStatus next, UserRole role, long userId);
}
