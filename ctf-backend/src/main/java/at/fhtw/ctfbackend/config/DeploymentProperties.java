package at.fhtw.ctfbackend.config;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Environment-specific Docker and SSH settings.
 *
 * <p>Native development keeps the historical defaults. Compose deployments
 * override them per stack so live and test never share networks, image tags or
 * container-name prefixes. The SSH port base and bind address stay validated as
 * part of the deployment contract; the current runtime reaches instances over
 * per-instance Docker networks and publishes no host SSH port.
 */
@Component
public class DeploymentProperties {

    /** Number of host SSH ports reserved per environment. */
    public static final int PORT_RANGE = 1000;

    private static final int MAX_DOCKER_NAME_LENGTH = 63;
    /** Leaves room for the 8-character instance id appended to container names. */
    private static final int MAX_PREFIX_LENGTH = 54;

    private static final Pattern DOCKER_NAME = Pattern.compile("^[a-z0-9][a-z0-9_.-]*$");
    private static final Pattern IPV4 = Pattern.compile(
            "^(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$");
    private static final Pattern IPV6_CHARS = Pattern.compile("^[0-9a-fA-F:]+$");

    private final String networkName;
    private final String resourcePrefix;
    private final int sshPortBase;
    private final String sshBindAddress;

    public DeploymentProperties(
            @Value("${ctf.docker.network-name:ctf-network}") String networkName,
            @Value("${ctf.docker.resource-prefix:ctf-}") String resourcePrefix,
            @Value("${ctf.ssh.port-base:30000}") int sshPortBase,
            @Value("${ctf.ssh.bind-address:0.0.0.0}") String sshBindAddress) {
        this.networkName = requireDockerName(
                networkName, "ctf.docker.network-name", MAX_DOCKER_NAME_LENGTH);
        this.resourcePrefix = requireDockerName(
                resourcePrefix, "ctf.docker.resource-prefix", MAX_PREFIX_LENGTH);
        this.sshPortBase = requirePortBase(sshPortBase);
        this.sshBindAddress = requireBindAddress(sshBindAddress);
    }

    public String getNetworkName() {
        return networkName;
    }

    public String getResourcePrefix() {
        return resourcePrefix;
    }

    public int getSshPortBase() {
        return sshPortBase;
    }

    public String getSshBindAddress() {
        return sshBindAddress;
    }

    private static String requireDockerName(String value, String property, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must not be blank");
        }
        if (value.length() > maxLength) {
            throw new IllegalStateException(
                    property + " must be at most " + maxLength + " characters");
        }
        if (!DOCKER_NAME.matcher(value).matches()) {
            throw new IllegalStateException(
                    property + " must start with a-z0-9 and contain only a-z0-9_.-");
        }
        return value;
    }

    private static int requirePortBase(int portBase) {
        int maxBase = 65535 - PORT_RANGE + 1;
        if (portBase < 1 || portBase > maxBase) {
            throw new IllegalStateException(
                    "ctf.ssh.port-base must reserve a " + PORT_RANGE
                            + "-port range inside 1..65535");
        }
        return portBase;
    }

    private static String requireBindAddress(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("ctf.ssh.bind-address must not be blank");
        }
        String address = value.trim();
        if (IPV4.matcher(address).matches()) {
            return address;
        }
        if (address.contains(":") && IPV6_CHARS.matcher(address).matches()) {
            try {
                if (InetAddress.getByName(address) instanceof Inet6Address) {
                    return address;
                }
            } catch (UnknownHostException ignored) {
                // Fall through to the validation error below.
            }
        }
        throw new IllegalStateException(
                "ctf.ssh.bind-address must be an IPv4 or IPv6 literal, got: " + address);
    }
}
