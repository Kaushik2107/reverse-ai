FROM nginx@sha256:83cc137be6094da4a311e2882a048eb15d463ff06250f4c05dd611d27468bdce
COPY nginx.conf /etc/nginx/nginx.conf
USER 10001:10001
ENTRYPOINT ["/usr/sbin/nginx"]
CMD ["-g", "daemon off;"]
