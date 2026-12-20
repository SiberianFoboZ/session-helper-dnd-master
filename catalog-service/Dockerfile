FROM node:24-alpine AS data
WORKDIR /data
COPY --from=srd upstream/docs docs
COPY --from=srd ru ru
COPY prepare.mjs aliases.json ./
RUN node prepare.mjs docs /bundle ru

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /app/target/catalog.jar app.jar
COPY --from=data /bundle /bundle
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]
