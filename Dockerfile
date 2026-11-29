# --- Derleme ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Derlemede kullanılan Node (Tailwind için) bu kitaplığı ister; imajda hazır gelmez.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libatomic1 \
    && rm -rf /var/lib/apt/lists/*

COPY .mvn .mvn
COPY mvnw pom.xml package.json package-lock.json ./
COPY src src

# Testler Docker gerektirir (Testcontainers); imaj derlenirken çalışmaz.
# Testler için: ./mvnw verify
RUN ./mvnw -B -ntp -DskipTests package

# --- Çalıştırma ---
FROM eclipse-temurin:25-jre
# curl: compose.yaml içindeki sağlık denetimi kullanır.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --no-create-home app
WORKDIR /app
COPY --from=build /workspace/target/shop-*.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
