package es.legadoescamado.anuario.api;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class TransfersTest {
    @Test void contract(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var status = new AtomicInteger(201);
        var calls = new AtomicInteger();
        var csv = "id,nombre,casa,rol,descripcion\r\n1,Ángel,C,R,\"Ñ, ¡sí!\"\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        server.createContext("/", x -> {
            try (x) {
                String path = x.getRequestURI().toString();
                int code = 200;
                byte[] data;
                if (path.equals("/openapi.json")) data = """
                        {"paths":{"/api/v1/importaciones":{"post":{}},"/api/v1/exportaciones/csv":{"get":{}}}}
                        """.getBytes();
                else if (path.equals("/api/v1/exportaciones/csv") && x.getRequestMethod().equals("GET")) {
                    data = csv.clone();
                    if (status.get() == 2) data[data.length - 4] = (byte) 0xff;
                    if (status.get() == 503) code = 503;
                } else {
                    assertEquals("/api/v1/importaciones", path);
                    assertEquals("POST", x.getRequestMethod());
                    assertEquals(0, x.getRequestBody().readAllBytes().length);
                    calls.incrementAndGet();
                    code = status.get();
                    if (code == 0) return;
                    if (code == 1) {
                        try { Thread.sleep(800); } catch (InterruptedException ignored) {}
                        return;
                    }
                    data = """
                            {"id":"00000000-0000-0000-0000-000000000001","origen":"potterdb","estado":"completado",
                            "secuencia":4,"paginas":1,"registros":3,"aceptados":2,"rechazados":1,"huella_csv":"abc"}
                            """.getBytes();
                }
                x.sendResponseHeaders(code, data.length);
                x.getResponseBody().write(data);
            }
        });
        server.start();
        try {
            var service = new ApiClient().transfers(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            assertEquals(new Transfers.Routes(true, true), service.routes().join());
            var target = dir.resolve("personajes.csv");
            service.csv(target,false).join();
            assertArrayEquals(csv, Files.readAllBytes(target));
            var batch = service.start().join();
            assertEquals(4L, batch.secuencia());
            assertEquals(2, batch.aceptados());
            assertEquals("abc", batch.huella_csv());
            for (int code : new int[]{409,422,500,502,503}) {
                status.set(code);
                var error = assertThrows(CompletionException.class, () -> service.start().join());
                assertTrue(error.getCause().getMessage().contains("" + code));
            }
            Files.writeString(target,"original");
            assertThrows(CompletionException.class, () -> service.csv(target,true).join());
            assertEquals("original", Files.readString(target));
            try (var files = Files.list(dir)) { assertEquals(1,files.count()); }
            status.set(2);
            assertThrows(CompletionException.class, () -> service.csv(target,true).join());
            assertEquals("original", Files.readString(target));
            try (var files = Files.list(dir)) { assertEquals(1,files.count()); }
            status.set(0);
            assertThrows(CompletionException.class, () -> service.start().join());
            status.set(1);
            var fast = new Transfers(service.http(), service.mapper(), service.base(), java.time.Duration.ofMillis(250));
            assertInstanceOf(java.net.http.HttpTimeoutException.class,
                    assertThrows(CompletionException.class, () -> fast.start().join()).getCause());
            assertEquals(8,calls.get());
        } finally { server.stop(0); }
    }
}
