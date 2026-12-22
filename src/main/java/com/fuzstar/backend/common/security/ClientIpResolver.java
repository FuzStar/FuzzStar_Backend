package com.fuzstar.backend.common.security;

import com.fuzstar.backend.config.SecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolves the real client IP without trusting arbitrary X-Forwarded-For headers.
 * X-Forwarded-For is only honored when the immediate peer is in trusted-proxies.
 */
@Component
public class ClientIpResolver {
    private final List<Cidr> trusted = new ArrayList<>();

    public ClientIpResolver(SecurityProperties props) {
        String raw = props.getTrustedProxies();
        if (raw != null && !raw.isBlank()) {
            for (String part : raw.split(",")) {
                String s = part.trim();
                if (!s.isEmpty()) {
                    try { trusted.add(Cidr.parse(s)); } catch (Exception ignored) { /* ignore invalid bootstrap entry */ }
                }
            }
        }
    }

    public String resolve(HttpServletRequest request) {
        String remote = normalize(request.getRemoteAddr());
        if (!isTrusted(remote)) {
            return remote;
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff == null || xff.isBlank()) {
            return remote;
        }
        String[] parts = xff.split(",");
        for (int i = parts.length - 1; i >= 0; i--) {
            String candidate = normalize(parts[i].trim());
            if (!candidate.isEmpty() && isValidIpLiteral(candidate) && !isTrusted(candidate)) {
                return candidate;
            }
        }
        return remote;
    }

    boolean isTrusted(String ip) {
        for (Cidr cidr : trusted) {
            if (cidr.contains(ip)) return true;
        }
        return false;
    }

    private static String normalize(String ip) {
        if (ip == null) return "";
        String s = ip.trim();
        if (s.startsWith("[") && s.endsWith("]")) s = s.substring(1, s.length() - 1);
        if ("0:0:0:0:0:0:0:1".equals(s)) return "127.0.0.1";
        return s;
    }

    private static boolean isValidIpLiteral(String s) {
        if (s.length() > 45) return false;
        return s.matches("[0-9a-fA-F:.]+");
    }

    private record Cidr(byte[] network, int prefix) {
        static Cidr parse(String value) throws Exception {
            if (value.contains("/")) {
                String[] parts = value.split("/", 2);
                InetAddress addr = InetAddress.getByName(parts[0]);
                return new Cidr(addr.getAddress(), Integer.parseInt(parts[1]));
            }
            InetAddress addr = InetAddress.getByName(value);
            return new Cidr(addr.getAddress(), addr.getAddress().length * 8);
        }

        boolean contains(String ip) {
            try {
                InetAddress addr = InetAddress.getByName(ip);
                byte[] b = addr.getAddress();
                if (b.length != network.length) return false;
                int full = prefix / 8;
                int rem = prefix % 8;
                for (int i = 0; i < full; i++) {
                    if (b[i] != network[i]) return false;
                }
                if (rem > 0) {
                    int mask = (0xFF << (8 - rem)) & 0xFF;
                    return (b[full] & mask) == (network[full] & mask);
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}
