FROM alpine:3.22
RUN apk add --no-cache openssh-server \
    && adduser -D -s /bin/sh ctfuser \
    && ssh-keygen -A \
    && mkdir -p /run/sshd
CMD ["/usr/sbin/sshd", "-D", "-e", "-o", "PasswordAuthentication=yes"]
