package com.donatrack.common.dto;

import com.donatrack.common.enums.CanalNotificacion;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;

@JsonIgnoreProperties(ignoreUnknown = true)
public class NotificacionRequestDto implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "El destinatario es obligatorio")
    private String destinatario;

    @NotNull(message = "El canal de notificación es obligatorio")
    private CanalNotificacion canal;

    @NotBlank(message = "El asunto es obligatorio")
    private String asunto;

    @NotBlank(message = "El cuerpo del mensaje es obligatorio")
    private String cuerpo;

    public NotificacionRequestDto() {}

    public NotificacionRequestDto(String destinatario, CanalNotificacion canal, String asunto, String cuerpo) {
        this.destinatario = destinatario;
        this.canal = canal;
        this.asunto = asunto;
        this.cuerpo = cuerpo;
    }

    public String getDestinatario() { return destinatario; }
    public void setDestinatario(String destinatario) { this.destinatario = destinatario; }

    public CanalNotificacion getCanal() { return canal; }
    public void setCanal(CanalNotificacion canal) { this.canal = canal; }

    public String getAsunto() { return asunto; }
    public void setAsunto(String asunto) { this.asunto = asunto; }

    public String getCuerpo() { return cuerpo; }
    public void setCuerpo(String cuerpo) { this.cuerpo = cuerpo; }
}
