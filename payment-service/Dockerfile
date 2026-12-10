FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY proto-api/pom.xml proto-api/
COPY payment-service/pom.xml payment-service/
COPY payment-client/pom.xml payment-client/
RUN mvn -B -ntp -q dependency:go-offline || true
COPY proto-api proto-api
COPY payment-service payment-service
COPY payment-client payment-client
# Юнит-тесты идут здесь же, как и в CI; интеграционные (Testcontainers) - локально
RUN mvn -B -ntp -DskipITs package

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /src/payment-service/target/payment-service-*.jar /app/app.jar
EXPOSE 9090 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
