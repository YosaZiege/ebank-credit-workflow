FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /app
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -q -pl "$MODULE" -am package -DskipTests && cp "$MODULE"/target/*.jar /app/service.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/service.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
