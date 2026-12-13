FROM busybox:1.37
RUN mkdir /empty
USER 10001
EXPOSE 8080
CMD ["httpd","-f","-p","8080","-h","/empty"]
