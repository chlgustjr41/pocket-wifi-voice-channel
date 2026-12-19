# TEST DATA. A stand-in for the router: the same OpenWrt line as its firmware,
# but for PCs, without Wi-Fi hardware and without the vendor's own admin page.
FROM openwrt/rootfs:x86-64-22.03.7

COPY network wireless /etc/config/
RUN echo "root:test-router" | chpasswd 2>/dev/null || printf 'test-router\ntest-router\n' | passwd root

# dnsmasq asks for a sandbox, which cannot work inside a container.
RUN sed -i '/procd_add_jail/d' /etc/init.d/dnsmasq

CMD ["/sbin/init"]
