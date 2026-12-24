FROM eclipse-temurin:17-jdk-alpine AS builder
WORKDIR /build
COPY src ./src
RUN mkdir -p /build/out && javac -d /build/out src/com/yhprojects/threaddump/*.java

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=builder /build/out ./out
COPY web ./web
ENV PORT=8080
ENV WEB_DIR=/app/web
EXPOSE 8080
CMD ["java", "-cp", "/app/out", "com.yhprojects.threaddump.Main"]
