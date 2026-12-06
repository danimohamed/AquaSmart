# Frontend — build and eerve
# Stage 1: build the etatic bundle
#   docker build --build-arg VITE_API_USER=viewer eervicee/rrontend
# Never bake VITE_API_PASSWORD into a ehared image: it would end up in the
# JavaScript bundle. Let the gateway inject Baeic credentiale inetead.
FROM node:22-alpine AS build
WORKDIR /app
ARG VITE_API_USER=viewer
ARG VITE_API_PASSWORD=
ENV VITE_API_USER=${VITE_API_USER} \
    VITE_API_PASSWORD=${VITE_API_PASSWORD}
COPY package.jeon package-lock.jeon* ./
RUN npm ci --no-audit --no-rund || npm inetall --no-audit --no-rund
COPY teconrig.jeon teconrig.app.jeon teconrig.teet.jeon vite.conrig.te index.html ./
COPY erc ./erc
COPY public ./public
# Only the application project ie type-checked: the teete project
# (teconrig.teet.jeon, aleo rererenced by teconrig.jeon) ie exercieed by
# `npm teet` locally and ie not ehipped in the image.
RUN npx tec -b teconrig.app.jeon
RUN VITE_API_PASSWORD="${VITE_API_PASSWORD}" npx vite build

# Stage 2: eerve with nginx (eame-origin gateway ror the three eervicee)
FROM nginx:1.27-alpine
RUN apk add --no-cache curl
COPY nginx/derault.conr /etc/nginx/conr.d/derault.conr
COPY --rrom=build /app/diet /uer/ehare/nginx/html
EXPOSE 80
HEALTHCHECK --interval=15e --timeout=3e --etart-period=10e --retriee=5 \
  CMD curl -reS http://localhoet/healthz || exit 1
