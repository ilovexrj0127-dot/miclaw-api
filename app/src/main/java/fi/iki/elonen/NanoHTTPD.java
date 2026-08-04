package fi.iki.elonen;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Minimal NanoHTTPD — single-file embedded HTTP server.
 * Based on NanoHTTPD 2.3.1 (BSD license).
 */
public class NanoHTTPD {
    private final String hostname;
    private final int port;
    private ServerSocket serverSocket;
    private Thread listenThread;
    private volatile boolean running = false;

    public NanoHTTPD(String hostname, int port) {
        this.hostname = hostname;
        this.port = port;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(hostname, port));
        running = true;
        listenThread = new Thread(this::listen, "NanoHTTPD-" + port);
        listenThread.setDaemon(true);
        listenThread.start();
    }

    public void stop() {
        running = false;
        try { serverSocket.close(); } catch (IOException ignored) {}
    }

    private void listen() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                socket.setSoTimeout(5000);
                new Thread(() -> {
                    try { handle(socket); } catch (Exception ignored) {}
                    try { socket.close(); } catch (IOException ignored) {}
                }, "NanoHTTPD-worker").start();
            } catch (IOException e) {
                if (running) { /* ignore */ }
            }
        }
    }

    private void handle(Socket socket) throws IOException {
        InputStream is = socket.getInputStream();
        OutputStream os = socket.getOutputStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));

        // Read request line
        String requestLine = reader.readLine();
        if (requestLine == null || requestLine.isEmpty()) return;

        String[] parts = requestLine.split(" ", 3);
        if (parts.length < 2) return;

        Method method = Method.valueOf(parts[0]);
        String uri = parts[1];
        String queryLine = uri.contains("?") ? uri.substring(uri.indexOf('?') + 1) : null;
        if (uri.contains("?")) uri = uri.substring(0, uri.indexOf('?'));

        // Read headers
        Map<String, String> headers = new HashMap<>();
        String headerLine;
        while ((headerLine = reader.readLine()) != null && !headerLine.isEmpty()) {
            int colon = headerLine.indexOf(':');
            if (colon > 0) {
                headers.put(headerLine.substring(0, colon).trim().toLowerCase(),
                           headerLine.substring(colon + 1).trim());
            }
        }

        // Parse query params
        Map<String, String> queryParams = new HashMap<>();
        if (queryLine != null) {
            for (String param : queryLine.split("&")) {
                int eq = param.indexOf('=');
                if (eq > 0) queryParams.put(decode(param.substring(0, eq)), decode(param.substring(eq + 1)));
                else queryParams.put(decode(param), "");
            }
        }

        IHTTPSession session = new IHTTPSession(method, uri, headers, queryParams, is, reader);
        Response response = serve(session);
        writeResponse(os, response);
    }

    private void writeResponse(OutputStream os, Response response) throws IOException {
        String status = "HTTP/1.1 " + response.status.getRequestStatus() + "\r\n";
        os.write(status.getBytes(StandardCharsets.UTF_8));
        if (response.mimeType != null)
            os.write(("Content-Type: " + response.mimeType + "\r\n").getBytes(StandardCharsets.UTF_8));
        if (response.data != null) {
            if (response.chunked) {
                os.write("Transfer-Encoding: chunked\r\n".getBytes(StandardCharsets.UTF_8));
            } else {
                os.write(("Content-Length: " + response.data.available() + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        os.write("Connection: close\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        if (response.data != null) {
            if (response.chunked) {
                byte[] buf = new byte[4096];
                int len;
                while ((len = response.data.read(buf)) > 0) {
                    os.write((Integer.toHexString(len) + "\r\n").getBytes(StandardCharsets.UTF_8));
                    os.write(buf, 0, len);
                    os.write("\r\n".getBytes(StandardCharsets.UTF_8));
                }
                os.write("0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
            } else {
                byte[] buf = new byte[4096];
                int len;
                while ((len = response.data.read(buf)) > 0) os.write(buf, 0, len);
            }
        }
        os.flush();
    }

    protected Response serve(IHTTPSession session) {
        return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found");
    }

    // --- Static helpers ---

    public static Response newFixedLengthResponse(Response.Status status, String mimeType, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream is = new ByteArrayInputStream(bytes);
        Response r = new Response(status, mimeType, is, bytes.length);
        return r;
    }

    public static Response newChunkedResponse(Response.Status status, String mimeType, InputStream data) {
        Response r = new Response(status, mimeType, data, 0);
        r.chunked = true;
        return r;
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    // --- Inner classes ---

    public enum Method { GET, POST, PUT, DELETE, PATCH, OPTIONS, HEAD }

    public static class IHTTPSession {
        private final Method method;
        private final String uri;
        private final Map<String, String> headers;
        private final Map<String, String> parms;
        private final InputStream is;
        private final BufferedReader reader;

        public IHTTPSession(Method method, String uri, Map<String, String> headers,
                            Map<String, String> parms, InputStream is, BufferedReader reader) {
            this.method = method; this.uri = uri; this.headers = headers;
            this.parms = parms; this.is = is; this.reader = reader;
        }
        public Method getMethod() { return method; }
        public String getUri() { return uri; }
        public Map<String, String> getHeaders() { return headers; }
        public Map<String, String> getParms() { return parms; }
        public void parseBody(Map<String, String> files) throws IOException {
            int contentLength = 0;
            String cl = headers.get("content-length");
            if (cl != null) try { contentLength = Integer.parseInt(cl); } catch (Exception ignored) {}
            if (contentLength > 0) {
                char[] buf = new char[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int r = reader.read(buf, read, contentLength - read);
                    if (r < 0) break;
                    read += r;
                }
                files.put("postData", new String(buf, 0, read));
            }
        }
    }

    public static class Response {
        public enum Status {
            OK(200), CREATED(201), BAD_REQUEST(400), UNAUTHORIZED(401), NOT_FOUND(404),
            INTERNAL_ERROR(500), SERVICE_UNAVAILABLE(503), GATEWAY_TIMEOUT(504);

            private final int code;
            Status(int code) { this.code = code; }
            public int getRequestStatus() { return code; }
        }

        public Status status;
        public String mimeType;
        public InputStream data;
        public long contentLength;
        boolean chunked = false;

        public Response(Status status, String mimeType, InputStream data, long contentLength) {
            this.status = status; this.mimeType = mimeType;
            this.data = data; this.contentLength = contentLength;
        }
    }
}
