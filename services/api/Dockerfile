# Java 中台镜像：多阶段构建
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/dedupe-api-0.1.0.jar app.jar
# 演示主图（APP_SEED_IMAGE_DIR 默认 demo-images），缺失时 seeder 会退化为占位图
COPY demo-images ./demo-images
EXPOSE 8080
ENV JAVA_OPTS="-Djava.awt.headless=true"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
