FROM eclipse-temurin:25-jdk
WORKDIR /opt/debate
COPY dist/jvm-debate-engine-v4.jar dist/
COPY datasets/ datasets/
COPY LICENSE .
COPY third-party/ third-party/
ENTRYPOINT ["java","--enable-preview","-Xmx512m","-Djvmdebate.threads=2","-jar","dist/jvm-debate-engine-v4.jar"]
CMD ["ask","--demo","--policy","VERIFIED"]
