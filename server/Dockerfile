FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S tomato && adduser -S tomato -G tomato
COPY --from=build /app/target/tomato-live-*.jar /app/app.jar
USER tomato
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
