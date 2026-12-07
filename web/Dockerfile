# Image de l'appli web MyTubeDesk pour la VM debian-java (ARM64)
# nginx:alpine est multi-arch : elle tourne sur ARM64.
FROM nginx:alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY index.html /usr/share/nginx/html/index.html
# ID client OAuth "Application Web" (secret GitHub GOOGLE_WEB_CLIENT_ID, non secret en soi)
ARG GOOGLE_WEB_CLIENT_ID=""
RUN sed -i "s|__GOOGLE_WEB_CLIENT_ID__|${GOOGLE_WEB_CLIENT_ID}|" /usr/share/nginx/html/index.html
