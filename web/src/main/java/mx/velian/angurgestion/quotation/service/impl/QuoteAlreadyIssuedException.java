package mx.velian.angurgestion.quotation.service.impl;

public class QuoteAlreadyIssuedException extends RuntimeException {
    private final long quoteId;

    public QuoteAlreadyIssuedException(long quoteId) {
        this.quoteId = quoteId;
    }

    public long getQuoteId() { return quoteId; }
}
