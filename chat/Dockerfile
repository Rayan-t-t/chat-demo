
# ---- Etapa 1: COMPILAR (con Maven y Java 17) ----
FROM maven:3.9-eclipse-temurin-17 AS construccion
WORKDIR /app

# Copiamos primero el pom.xml y luego el código fuente
COPY pom.xml .
COPY src ./src

# Los mismos comandos que ejecutas tú en tu terminal
RUN mvn -q compile dependency:copy-dependencies -DincludeScope=runtime

# ---- Etapa 2: EJECUTAR (imagen pequeña, solo con Java) ----
FROM eclipse-temurin:17-jre
WORKDIR /app

# Nos llevamos solo lo compilado y las librerías, no Maven ni el código
COPY --from=construccion /app/target/classes ./classes
COPY --from=construccion /app/target/dependency ./dependency

# TEMPORAL (diagnóstico de red a MongoDB Atlas): volver al CMD original después de la prueba.
CMD ["bash", "-c", "timeout 5 bash -c 'cat < /dev/null > /dev/tcp/ac-7bwvwro-shard-00-00.m02odnv.mongodb.net/27017' && echo CONEXION_OK || echo CONEXION_FALLA; sleep 300"]