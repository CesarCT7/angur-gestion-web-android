package mx.velian.angurgestion.sale.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import mx.velian.angurgestion.quotation.dto.QuoteLineForm;

public class SaleEditForm {
    @NotBlank
    private String version;

    @Valid
    private List<QuoteLineForm> items = new ArrayList<>();

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public List<QuoteLineForm> getItems() { return items; }
    public void setItems(List<QuoteLineForm> items) { this.items = items == null ? new ArrayList<>() : items; }
}
