# Test voice server: the same uMurmur version and TLS library as the router
# package (OpenWrt 22.03: umurmur-mbedtls 0.2.20).
FROM debian:bookworm-slim AS build
ARG UMURMUR_REF=0.2.20
RUN apt-get update && apt-get install -y --no-install-recommends \
    git ca-certificates build-essential cmake pkg-config openssl \
    libmbedtls-dev libconfig-dev libprotobuf-c-dev protobuf-c-compiler protobuf-compiler
RUN git clone -q https://github.com/umurmur/umurmur /src \
 && cd /src && git checkout -q "$UMURMUR_REF" \
 && cmake -S . -B out -DSSL=mbedtls && cmake --build out -j4 \
 && install -D "$(find out -name umurmurd -type f | head -1)" /out/umurmurd
RUN openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj "/CN=wifivc-test" \
    -keyout /out/private_key.key -out /out/certificate.crt

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
    libmbedtls14 libconfig9 libprotobuf-c1 && rm -rf /var/lib/apt/lists/*
COPY --from=build /out/umurmurd /usr/local/bin/umurmurd
COPY --from=build /out/private_key.key /out/certificate.crt /etc/umurmur/
COPY umurmur.conf /etc/umurmur/umurmur.conf
EXPOSE 64738/tcp 64738/udp
CMD ["umurmurd", "-d", "-c", "/etc/umurmur/umurmur.conf"]
