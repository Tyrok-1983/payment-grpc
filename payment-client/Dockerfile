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
RUN mvn -B -ntp -DskipITs package -pl payment-client -am

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /src/payment-client/target/payment-client-*.jar /app/app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
