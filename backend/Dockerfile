FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/*.jar /app/app.jar
ENV SPRING_PROFILES_ACTIVE=render REQUIRE_CLOUDINARY=true UPLOAD_DIR=/tmp/uploads
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-XX:MaxRAMPercentage=60","-XX:+UseSerialGC","-jar","/app/app.jar"]
