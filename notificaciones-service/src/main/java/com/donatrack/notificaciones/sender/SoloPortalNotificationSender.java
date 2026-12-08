package com.donatrack.notificaciones.sender;

import com.donatrack.common.enums.CanalNotificacion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Estrategia para usuarios que eligieron recibir avisos únicamente en la bandeja
 * interna del portal (sin envíos externos por email, SMS ni WhatsApp).
 */
@Component
public class SoloPortalNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(SoloPortalNotificationSender.class);

    @Override
    public CanalNotificacion getCanal() {
        return CanalNotificacion.NINGUNO;
    }

    @Override
    public boolean enviar(String destinatario, String asunto, String mensaje) {
        log.info("Notificación registrada solo en bandeja del portal (sin envío externo) para '{}': {}", destinatario, asunto);
        return true;
    }
}
