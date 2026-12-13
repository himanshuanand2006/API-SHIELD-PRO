FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY MockEcommerceServer.java .
RUN javac MockEcommerceServer.java

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/MockEcommerceServer*.class ./
EXPOSE 8081
CMD ["java", "MockEcommerceServer"]
