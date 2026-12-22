FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn clean package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/expense-tracker-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
# If PostgreSQL can't be reached, start with the demo only instead of not starting (see StandbyDatabase).
ENV APP_DB_FALLBACK=memory
ENTRYPOINT ["java", "-Dspring.profiles.active=prod", "-jar", "app.jar"]