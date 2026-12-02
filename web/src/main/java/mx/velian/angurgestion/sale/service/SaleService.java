package mx.velian.angurgestion.sale.service;

import java.util.List;
import java.util.Optional;

import mx.velian.angurgestion.auth.model.UserRole;
import mx.velian.angurgestion.quotation.model.QuoteLine;
import mx.velian.angurgestion.sale.dto.SaleEditForm;
import mx.velian.angurgestion.sale.model.SaleDetail;
import mx.velian.angurgestion.sale.model.SaleOperation;
import mx.velian.angurgestion.sale.model.SaleSummary;

public interface SaleService {
    List<SaleSummary> findAll(String search, String status, UserRole role, long userId);
    Optional<SaleDetail> findById(long id, UserRole role, long userId);
    Optional<SaleOperation> findByOperationKey(String key);
    SaleOperation registerQuote(long quoteId, Long clientId, List<QuoteLine> lines, String key, long sellerId);
    void update(long id, SaleEditForm form, long userId, UserRole role);
    void cancel(long id, String version, long userId, UserRole role);
}
