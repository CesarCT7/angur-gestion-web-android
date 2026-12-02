package mx.velian.angurgestion.quotation.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class QuoteForm {
    @NotBlank(message = "Vuelve a abrir el formulario e inténtalo otra vez.")
    @Pattern(regexp = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}",
            message = "La clave de la cotización no es válida.")
    private String operationKey;

    @Size(max = 1000, message = "Las observaciones no pueden superar 1000 caracteres.")
    private String observations;

    @Size(max = 120, message = "El nombre no puede superar 120 caracteres.")
    private String recipient;
    public String getRecipient() { return recipient; }
    public void setRecipient(String recipient) { this.recipient = recipient; }

    @Valid
    private List<QuoteLineForm> items = new ArrayList<>(List.of(new QuoteLineForm()));

    public String getOperationKey() { return operationKey; }
    public void setOperationKey(String operationKey) { this.operationKey = operationKey; }
    public String getObservations() { return observations; }
    public void setObservations(String observations) { this.observations = observations; }
    public List<QuoteLineForm> getItems() { return items; }
    public void setItems(List<QuoteLineForm> items) { this.items = items == null ? new ArrayList<>() : items; }
}
