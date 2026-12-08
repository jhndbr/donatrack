FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S donatrack && adduser -S donatrack -G donatrack \
    && mkdir -p /app/uploads/donaciones \
    && chown -R donatrack:donatrack /app

COPY --chown=donatrack:donatrack target/*-1.0.0-SNAPSHOT.jar /app/app.jar

USER donatrack
EXPOSE 8082

HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
  CMD wget -qO- http://localhost:8082/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
