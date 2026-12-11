package io.github.lengsukq.opaldesk.daemon.stream;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/** Independent, temporary loopback-only TLS service for a locally authorized USB reverse session. */
final class UsbReverseTlsListener implements Closeable {
    interface Dispatch { void accept(SSLSocket client, String secret); }

    private final SSLServerSocket server;
    private final Set<SSLSocket> clients = new HashSet<>();
    private final String secret;
    private final Dispatch dispatch;
    private boolean closed;

    UsbReverseTlsListener(SSLContext tls, Dispatch dispatch) throws IOException {
        this.dispatch = dispatch;
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >>> 4) & 15, 16));
            hex.append(Character.forDigit(b & 15, 16));
        }
        secret = hex.toString();
        SSLServerSocket socket = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
        try {
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 4);
            RemoteTlsAcceptor.applySecureTlsProtocols(socket.getSupportedProtocols(), socket::setEnabledProtocols);
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
        server = socket;
    }

    int port() { return server.getLocalPort(); }
    String secret() { return secret; }

    synchronized int state(RemoteSessionRegistry sessions) {
        if (closed) return -1;
        for (SSLSocket client : clients) {
            if (sessions.hasDesktopTransport(client)) return 1;
        }
        return 0;
    }

    void start() {
        Thread thread = new Thread(this::acceptLoop, "OpalUsbReverseTls");
        thread.setDaemon(true);
        thread.start();
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                SSLSocket client = (SSLSocket) server.accept();
                synchronized (this) {
                    if (closed || clients.size() >= 4 || !client.getInetAddress().isLoopbackAddress()) {
                        client.close();
                        continue;
                    }
                    clients.add(client);
                }
                Thread worker = new Thread(() -> {
                    try { dispatch.accept(client, secret); }
                    finally {
                        ClientSession.closeTransportQuietly(client);
                        synchronized (UsbReverseTlsListener.this) { clients.remove(client); }
                    }
                }, "OpalUsbReverseTlsClient");
                worker.setDaemon(true);
                worker.start();
            } catch (IOException | RuntimeException e) {
                close();
            }
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        ClientSession.closeTransportQuietly(server);
        for (SSLSocket client : clients) ClientSession.closeTransportQuietly(client);
        clients.clear();
    }
}
