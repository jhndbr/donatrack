package com.donatrack.logistica.config;

import com.donatrack.logistica.domain.Camion;
import com.donatrack.logistica.domain.CoordenadaGPS;
import com.donatrack.logistica.domain.Entrega;
import com.donatrack.logistica.domain.Ruta;
import com.donatrack.logistica.repository.CamionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class LogisticaDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(LogisticaDataInitializer.class);

    private final CamionRepository camionRepository;
    private final MongoTemplate mongoTemplate;

    public LogisticaDataInitializer(CamionRepository camionRepository) {
        this(camionRepository, null);
    }

    @Autowired
    public LogisticaDataInitializer(CamionRepository camionRepository,
                                    @Autowired(required = false) MongoTemplate mongoTemplate) {
        this.camionRepository = camionRepository;
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(String... args) {
        migrarDocumentosSinVersion();

        if (camionRepository.count() == 0) {
            log.info("Inicializando flota inicial de camiones en MongoDB...");

            Camion c1 = new Camion("AF123CD", "Mercedes-Benz Accelo 815", 18.5, 3.2, 3500.0);
            c1.setChoferNombre("Carlos Gómez");
            c1.setChoferUsuario("chofer@donatrack.org");
            c1.setUbicacionActual(new CoordenadaGPS(-34.603722, -58.381592, 35.0, LocalDateTime.now(), "Av. 9 de Julio y Corrientes, CABA"));

            Camion c2 = new Camion("AE789XY", "Iveco Daily 70C17", 14.0, 2.9, 2500.0);
            c2.setChoferNombre("Martín Rodríguez");
            c2.setChoferUsuario("chofer.ae789xy@donatrack.org");
            c2.setUbicacionActual(new CoordenadaGPS(-34.598500, -58.420100, 28.5, LocalDateTime.now().minusMinutes(5), "Av. Medrano 951, CABA"));

            List<Camion> flotaInicial = List.of(c1, c2);
            camionRepository.saveAll(flotaInicial);
            log.info("Flota de {} camiones registrada en MongoDB exitosamente.", flotaInicial.size());
        }
    }

    /**
     * Backfill seguro del campo @Version en documentos previos a la incorporación de optimistic locking,
     * evitando que Spring Data MongoDB interprete documentos existentes con version=null como nuevos (E11000).
     */
    private void migrarDocumentosSinVersion() {
        if (mongoTemplate == null) {
            return;
        }
        try {
            Query sinVersion = Query.query(Criteria.where("version").exists(false));
            Update initVersion = Update.update("version", 0L);
            long cMod = mongoTemplate.updateMulti(sinVersion, initVersion, Camion.class).getModifiedCount();
            long rMod = mongoTemplate.updateMulti(sinVersion, initVersion, Ruta.class).getModifiedCount();
            long eMod = mongoTemplate.updateMulti(sinVersion, initVersion, Entrega.class).getModifiedCount();
            if (cMod + rMod + eMod > 0) {
                log.info("Backfill de @Version completado en MongoDB: camiones={}, rutas={}, entregas={}", cMod, rMod, eMod);
            }
        } catch (Exception e) {
            log.warn("No se pudo ejecutar backfill de @Version en MongoDB: {}", e.getMessage());
        }
    }
}
