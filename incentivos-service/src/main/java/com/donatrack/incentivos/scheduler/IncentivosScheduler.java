package com.donatrack.incentivos.scheduler;

import com.donatrack.incentivos.domain.PerfilDonanteIncentivo;
import com.donatrack.incentivos.domain.ProgresoMision;
import com.donatrack.incentivos.domain.RankingMensual;
import com.donatrack.incentivos.repository.PerfilDonanteIncentivoRepository;
import com.donatrack.incentivos.repository.ProgresoMisionRepository;
import com.donatrack.incentivos.repository.RankingMensualRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Component
public class IncentivosScheduler {

    private static final Logger log = LoggerFactory.getLogger(IncentivosScheduler.class);

    private final PerfilDonanteIncentivoRepository perfilRepository;
    private final ProgresoMisionRepository progresoRepository;
    private final RankingMensualRepository rankingRepository;

    @org.springframework.beans.factory.annotation.Value("${donatrack.ranking.incluir-mes-actual:false}")
    private boolean incluirMesActual = false;

    public IncentivosScheduler(PerfilDonanteIncentivoRepository perfilRepository,
                               ProgresoMisionRepository progresoRepository,
                               RankingMensualRepository rankingRepository) {
        this.perfilRepository = perfilRepository;
        this.progresoRepository = progresoRepository;
        this.rankingRepository = rankingRepository;
    }

    /**
     * Cronjob: Al cierre de cada mes (o según expresión configurada en donatrack.cron.ranking-mensual),
     * ejecuta el cálculo del ranking mensual de donantes más activos según misiones cumplidas.
     * Por defecto se ejecuta el primer día de cada mes a las 00:00; en entornos de prueba puede configurarse
     * vía DONATRACK_CRON_RANKING_MENSUAL (ej. cada 5 minutos: 0 * /5 * * * *).
     */
    @Scheduled(cron = "${donatrack.cron.ranking-mensual:0 0 0 1 * ?}")
    @Transactional
    public void ejecutarCalculoRankingMensual() {
        LocalDate hoy = LocalDate.now();
        LocalDate mesAnterior = hoy.minusMonths(1);
        calcularRankingParaMes(mesAnterior.getYear(), mesAnterior.getMonthValue());
        if (incluirMesActual) {
            calcularRankingParaMes(hoy.getYear(), hoy.getMonthValue());
        }
    }

    @Transactional
    public List<RankingMensual> calcularRankingParaMes(int anio, int mes) {
        log.info("Iniciando calculo del ranking mensual de donantes activos para {}/{}", mes, anio);

        // Limpiar cálculos previos para idempotencia del cierre mensual
        rankingRepository.deleteByAnioAndMes(anio, mes);
        rankingRepository.flush();

        List<PerfilDonanteIncentivo> perfiles = perfilRepository.findAll();

        record DonanteMisiones(PerfilDonanteIncentivo perfil, int totalMisiones) {}

        List<DonanteMisiones> ranking = perfiles.stream()
                .map(p -> {
                    List<ProgresoMision> todas = progresoRepository.findByIdDonanteAndCompletadaTrue(p.getIdDonante());
                    long filtradas = todas.stream()
                            .filter(pm -> pm.getFechaCompletada() != null
                                    && pm.getFechaCompletada().getYear() == anio
                                    && pm.getFechaCompletada().getMonthValue() == mes)
                            .count();
                    boolean hayFechasDefinidas = todas.stream().anyMatch(pm -> pm.getFechaCompletada() != null);
                    int misionesCompletadas = hayFechasDefinidas ? (int) filtradas : todas.size();
                    return new DonanteMisiones(p, misionesCompletadas);
                })
                .sorted(Comparator.comparingInt(DonanteMisiones::totalMisiones).reversed())
                .toList();

        List<RankingMensual> resultados = new java.util.ArrayList<>();
        int pos = 1;
        for (DonanteMisiones dm : ranking) {
            RankingMensual rm = new RankingMensual(
                    anio,
                    mes,
                    pos++,
                    dm.perfil().getIdDonante(),
                    dm.perfil().getNombre(),
                    dm.totalMisiones()
            );
            resultados.add(rankingRepository.save(rm));
        }

        log.info("Finalizado calculo de ranking mensual para {}/{} con {} participantes", mes, anio, ranking.size());
        return resultados;
    }

    /**
     * Control de racha mensual (CU-49 / CU-54):
     * Si un donante pasa un mes sin colaborar, su progreso en misiones de racha se reinicia a 0.
     */
    @Scheduled(cron = "${donatrack.cron.control-racha:0 0 1 1 * ?}")
    @Transactional
    public void verificarYResetearRachasMensuales() {
        log.info("Iniciando control mensual de racha para donantes...");
        List<ProgresoMision> progresosRacha = progresoRepository.findAll().stream()
                .filter(p -> !p.isCompletada() && p.getMision().getTipo() == com.donatrack.incentivos.domain.Mision.TipoMision.RACHA)
                .toList();

        java.time.YearMonth mesAnterior = java.time.YearMonth.now().minusMonths(1);
        for (ProgresoMision p : progresosRacha) {
            PerfilDonanteIncentivo perfil = perfilRepository.findByIdDonante(p.getIdDonante()).orElse(null);
            if (perfil != null) {
                boolean sinActividadMesAnterior = perfil.getUltimaDonacionFecha() == null
                        || java.time.YearMonth.from(perfil.getUltimaDonacionFecha()).isBefore(mesAnterior);
                if (sinActividadMesAnterior) {
                    p.resetearProgreso();
                    progresoRepository.save(p);
                    perfil.setRachaMesesConsecutivos(0);
                    perfilRepository.save(perfil);
                    log.info("Racha reiniciada a 0 para donante id={} por inactividad mensual.", perfil.getIdDonante());
                }
            }
        }
    }
}
