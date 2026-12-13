FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml Snapshot.java ./
RUN javac Snapshot.java && mvn -q -ntp dependency:copy-dependencies -DincludeArtifactIds=mysql-connector-j -DoutputDirectory=/build/lib
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/lib ./lib
COPY --from=build /build/Snapshot.class .
EXPOSE 8080
ENTRYPOINT ["java","-cp",".:lib/*","Snapshot"]
