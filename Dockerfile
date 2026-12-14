FROM eclipse-temurin:17-jre-alpine
ARG SERVICE_NAME
RUN addgroup -S nexus && adduser -S nexus -G nexus
WORKDIR /app
COPY ${SERVICE_NAME}/build/libs/*.jar app.jar
RUN chown nexus:nexus app.jar
USER nexus
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseG1GC", "-jar", "/app/app.jar"]
