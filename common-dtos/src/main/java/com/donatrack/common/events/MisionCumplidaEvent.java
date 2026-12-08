package com.donatrack.common.events;

import com.donatrack.common.enums.CanalNotificacion;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.io.Serializable;
import java.time.LocalDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MisionCumplidaEvent implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long idDonante;
    private String nombreDonante;
    private String emailDonante;
    private String tipoMision;
    private String nombreInsignia;
    private String descripcionInsignia;
    private String categoriaActual;
    private CanalNotificacion canalPreferido;
    private String contactoPreferido;
    private LocalDateTime timestamp;

    public MisionCumplidaEvent() {
        this.timestamp = LocalDateTime.now();
        this.canalPreferido = CanalNotificacion.EMAIL;
    }

    public MisionCumplidaEvent(Long idDonante, String nombreDonante, String emailDonante,
                                String tipoMision, String nombreInsignia,
                                String descripcionInsignia, String categoriaActual) {
        this(idDonante, nombreDonante, emailDonante, tipoMision, nombreInsignia,
             descripcionInsignia, categoriaActual, CanalNotificacion.EMAIL, emailDonante);
    }

    public MisionCumplidaEvent(Long idDonante, String nombreDonante, String emailDonante,
                                String tipoMision, String nombreInsignia,
                                String descripcionInsignia, String categoriaActual,
                                CanalNotificacion canalPreferido, String contactoPreferido) {
        this.idDonante = idDonante;
        this.nombreDonante = nombreDonante;
        this.emailDonante = emailDonante;
        this.tipoMision = tipoMision;
        this.nombreInsignia = nombreInsignia;
        this.descripcionInsignia = descripcionInsignia;
        this.categoriaActual = categoriaActual;
        this.canalPreferido = canalPreferido != null ? canalPreferido : CanalNotificacion.EMAIL;
        this.contactoPreferido = contactoPreferido != null ? contactoPreferido : emailDonante;
        this.timestamp = LocalDateTime.now();
    }

    public Long getIdDonante() { return idDonante; }
    public void setIdDonante(Long idDonante) { this.idDonante = idDonante; }

    public String getNombreDonante() { return nombreDonante; }
    public void setNombreDonante(String nombreDonante) { this.nombreDonante = nombreDonante; }

    public String getEmailDonante() { return emailDonante; }
    public void setEmailDonante(String emailDonante) { this.emailDonante = emailDonante; }

    public String getTipoMision() { return tipoMision; }
    public void setTipoMision(String tipoMision) { this.tipoMision = tipoMision; }

    public String getNombreInsignia() { return nombreInsignia; }
    public void setNombreInsignia(String nombreInsignia) { this.nombreInsignia = nombreInsignia; }

    public String getDescripcionInsignia() { return descripcionInsignia; }
    public void setDescripcionInsignia(String descripcionInsignia) { this.descripcionInsignia = descripcionInsignia; }

    public String getCategoriaActual() { return categoriaActual; }
    public void setCategoriaActual(String categoriaActual) { this.categoriaActual = categoriaActual; }

    public CanalNotificacion getCanalPreferido() { return canalPreferido; }
    public void setCanalPreferido(CanalNotificacion canalPreferido) { this.canalPreferido = canalPreferido; }

    public String getContactoPreferido() { return contactoPreferido; }
    public void setContactoPreferido(String contactoPreferido) { this.contactoPreferido = contactoPreferido; }

    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
}
