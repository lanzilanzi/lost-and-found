# 多阶段构建：第一阶段用 Maven 打包，第二阶段只保留 JRE 与 jar
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 使用国内镜像加速依赖下载；如需官方源可删除此段
RUN mkdir -p /root/.m2 && cat > /root/.m2/settings.xml <<'EOF'
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <mirrors>
    <mirror>
      <id>aliyun</id>
      <mirrorOf>central</mirrorOf>
      <name>aliyun maven</name>
      <url>https://maven.aliyun.com/repository/public</url>
    </mirror>
  </mirrors>
</settings>
EOF

COPY pom.xml ./
COPY src ./src

# 前端构建产物已在 src/main/resources/static 中，无需 Node
RUN mvn -B -DskipTests package

# ---------- 运行镜像 ----------
FROM eclipse-temurin:17-jre-jammy

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --system --uid 10001 --create-home appuser \
    && mkdir -p /app/data /app/uploads \
    && chown -R appuser:appuser /app

WORKDIR /app
COPY --from=build /build/target/lost-and-found.jar /app/app.jar

USER appuser
EXPOSE 8080

ENV TZ=Asia/Shanghai \
    SERVER_PORT=8080 \
    APP_UPLOAD_DIR=/app/uploads \
    SPRING_DATASOURCE_URL=jdbc:sqlite:/app/data/lost_and_found.db \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${PORT:-8080}/api/health" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dserver.port=${PORT:-8080} -jar /app/app.jar"]
