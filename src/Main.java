import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Executors;

/** StockVision HTTP server: static pages and REST API. */
public class Main {
    private static final long SESSION_MS = 8 * 60 * 60 * 1000L;
    private static final Map<String, Session> sessions = new HashMap<>();
    private static final Object LOCK = new Object();
    private static Store store;

    record Session(String email, long expires) {}

    static final class ApiError extends RuntimeException {
        final int status;
        ApiError(int status, String message) { super(message); this.status = status; }
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        store = new Store(Path.of("data"));
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("0.0.0.0"), port), 0);
        } catch (BindException e) {
            System.out.println("Port " + port + " is already in use. Close the other app or set a different PORT.");
            return;
        }
        server.createContext("/", Main::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("StockVision is running at http://localhost:" + port);
        System.out.println("Demo login: demo@stockvision.com / demo1234");
    }

    private static void handle(HttpExchange ex) throws IOException {
        try (ex) {
            String path = ex.getRequestURI().getPath();
            try {
                if (path.startsWith("/api/")) api(ex, path.substring(5));
                else page(ex, path);
            } catch (ApiError e) {
                json(ex, e.status, Json.obj("error", e.getMessage()));
            } catch (Exception e) {
                e.printStackTrace();
                json(ex, 500, Json.obj("error", "Something went wrong on the server"));
            }
        }
    }

    private static void page(HttpExchange ex, String path) throws IOException {
        boolean loggedIn;
        synchronized (LOCK) { loggedIn = currentUser(ex) != null; }
        if (path.equals("/app") && !loggedIn) { redirect(ex, "/login"); return; }
        if ((path.equals("/login") || path.equals("/register")) && loggedIn) { redirect(ex, "/app"); return; }
        String file = switch (path) {
            case "/" -> "index.html";
            case "/login", "/register" -> "auth.html";
            case "/app" -> "app.html";
            case "/styles.css", "/common.js", "/home.js", "/auth.js", "/app.js", "/charts.js" -> path.substring(1);
            default -> null;
        };
        if (file == null) { redirect(ex, "/"); return; }
        String type = file.endsWith(".css") ? "text/css" : file.endsWith(".js") ? "text/javascript" : "text/html";
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        send(ex, 200, type + "; charset=utf-8", Files.readAllBytes(Path.of("web", file)));
    }

    private static void api(HttpExchange ex, String route) throws IOException {
        String method = ex.getRequestMethod();
        Map<String, String> q = parse(ex.getRequestURI().getRawQuery());
        int limit = route.startsWith("import/") ? 5_000_000 : 20_000;
        byte[] raw = ex.getRequestBody().readNBytes(limit + 1);
        if (raw.length > limit) throw new ApiError(413, "Request is too large");
        Map<String, String> body = parse(new String(raw, StandardCharsets.UTF_8));
        Object result;
        synchronized (LOCK) {
            String key = method + " " + route;
            switch (key) {
                case "POST register" -> result = register(ex, body);
                case "POST login" -> result = login(ex, body);
                case "POST contact" -> {
                    store.messages.add(new String[] {text(body, "name", 60), email(body), text(body, "message", 500), LocalDate.now().toString()});
                    store.save();
                    result = Json.obj("ok", true);
                }
                case "POST logout" -> {
                    String t = token(ex);
                    if (t != null) sessions.remove(t);
                    cookie(ex, "", 0);
                    result = Json.obj("ok", true);
                }
                default -> {
                    Store.User user = currentUser(ex);
                    if (user == null) throw new ApiError(401, "Please log in");
                    result = secured(ex, key, user, q, body);
                }
            }
        }
        json(ex, 200, result);
    }

    private static Object secured(HttpExchange ex, String key, Store.User user, Map<String, String> q, Map<String, String> body) throws IOException {
        switch (key) {
            case "GET me" -> { return Json.obj("name", user.name, "email", user.email); }
            case "GET report" -> { return Analytics.report(store, (int) clamp(q.get("days"), 7, 180, 30)); }
            case "GET forecast" -> { return Analytics.forecast(store, product(q), (int) clamp(q.get("weeks"), 1, 12, 4)); }
            case "GET movements" -> {
                List<Map<String, Object>> out = new ArrayList<>();
                var list = new ArrayList<>(store.movements);
                list.sort(Comparator.comparing(Store.Movement::date).thenComparing(Store.Movement::id).reversed());
                for (var m : list) {
                    var p = store.products.get(m.productId());
                    out.add(Json.obj("id", m.id(), "productId", p.id, "sku", p.sku, "name", p.name, "type", m.type(),
                            "qty", m.qty(), "date", m.date().toString(), "note", m.note()));
                }
                return out;
            }
            case "POST products" -> saveProduct(null, body);
            case "POST products/update" -> saveProduct(product(body), body);
            case "POST products/delete" -> store.deleteProduct(product(body).id);
            case "POST movements" -> {
                var p = product(body);
                String type = body.getOrDefault("type", "");
                if (!type.equals("IN") && !type.equals("OUT")) throw new ApiError(400, "Choose stock in or stock out");
                int qty = (int) number(body, "qty", 1, 1_000_000, true);
                LocalDate date;
                try { date = LocalDate.parse(body.getOrDefault("date", "")); }
                catch (Exception e) { throw new ApiError(400, "Enter a valid date"); }
                if (date.isAfter(LocalDate.now())) throw new ApiError(400, "Date cannot be in the future");
                if (date.isBefore(p.created)) throw new ApiError(400, "Date cannot be before the product was added (" + p.created + ")");
                // Stock must never go below zero on the chosen date or any later date.
                if (type.equals("OUT")) {
                    TreeMap<LocalDate, Integer> net = new TreeMap<>();
                    for (var m : store.movements)
                        if (m.productId() == p.id) net.merge(m.date(), m.type().equals("IN") ? m.qty() : -m.qty(), Integer::sum);
                    int balance = p.stock, available = p.stock;
                    for (var e : net.descendingMap().entrySet()) {
                        if (!e.getKey().isAfter(date)) break;
                        balance -= e.getValue();
                        available = Math.min(available, balance);
                    }
                    if (qty > available) throw new ApiError(400, "Only " + Math.max(0, available) + " units are available for that date");
                }
                p.stock += type.equals("IN") ? qty : -qty;
                store.addMovement(p.id, type, qty, date, optional(body, "note", 100));
            }
            case "POST import/products" -> { return Importer.products(store, body.getOrDefault("csv", "")); }
            case "POST import/movements" -> {
                return Importer.movements(store, body.getOrDefault("csv", ""), "history".equals(body.get("mode")));
            }
            case "POST data/clear" -> {
                if (!"DELETE".equals(body.get("confirm"))) throw new ApiError(400, "Type DELETE to confirm");
                store.backup();
                store.products.clear();
                store.movements.clear();
            }
            case "POST profile" -> user.name = text(body, "name", 60);
            case "POST password" -> {
                if (!store.passwordMatches(user, body.getOrDefault("current", ""))) throw new ApiError(400, "Current password is wrong");
                String next = password(body, "next");
                user.hash = Store.hash(next, user.salt);
                String mine = token(ex);
                sessions.entrySet().removeIf(e -> e.getValue().email().equals(user.email) && !e.getKey().equals(mine));
            }
            default -> throw new ApiError(404, "Not found");
        }
        store.save();
        return Json.obj("ok", true);
    }

    private static void saveProduct(Store.Product existing, Map<String, String> b) {
        prepareProduct(existing, b).run();
    }

    /** Validates the fields and returns the change, so imports can check every row before applying. */
    static Runnable prepareProduct(Store.Product existing, Map<String, String> b) {
        String sku = text(b, "sku", 20).toUpperCase(Locale.ROOT);
        for (var o : store.products.values())
            if (o != existing && o.sku.equals(sku)) throw new ApiError(400, "This SKU already exists");
        // Validate everything before changing the product.
        String name = text(b, "name", 80), category = text(b, "category", 40), supplier = text(b, "supplier", 60);
        double cost = number(b, "cost", 0.01, 10_000_000, false), price = number(b, "price", 0.01, 10_000_000, false);
        int safety = (int) number(b, "safety", 0, 1_000_000, true), lead = (int) number(b, "leadDays", 0, 365, true);
        int opening = existing == null ? (int) number(b, "stock", 0, 1_000_000, true) : 0;
        return () -> {
        var p = existing == null ? new Store.Product() : existing;
        p.sku = sku; p.name = name; p.category = category; p.supplier = supplier;
        p.cost = cost; p.price = price; p.safety = safety; p.leadDays = lead;
        if (existing == null) {
            p.created = LocalDate.now();
            p.stock = opening;
            store.addProduct(p);
            if (opening > 0) store.addMovement(p.id, "IN", opening, p.created, "Opening stock");
        }
        };
    }

    private static Object register(HttpExchange ex, Map<String, String> b) throws IOException {
        String name = text(b, "name", 60), email = email(b), pass = password(b, "password");
        if (store.users.containsKey(email)) throw new ApiError(400, "An account with this email already exists");
        store.addUser(name, email, pass);
        store.save();
        return Json.obj("ok", true);
    }

    private static Object login(HttpExchange ex, Map<String, String> b) {
        Store.User u = store.users.get(b.getOrDefault("email", "").trim().toLowerCase(Locale.ROOT));
        if (u == null || !store.passwordMatches(u, b.getOrDefault("password", ""))) throw new ApiError(401, "Wrong email or password");
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String t = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(t, new Session(u.email, System.currentTimeMillis() + SESSION_MS));
        cookie(ex, t, SESSION_MS / 1000);
        return Json.obj("ok", true);
    }

    private static void cookie(HttpExchange ex, String value, long maxAge) {
        ex.getResponseHeaders().add("Set-Cookie", "sv_session=" + value + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + maxAge);
    }

    private static String token(HttpExchange ex) {
        for (String header : ex.getRequestHeaders().getOrDefault("Cookie", List.of()))
            for (String part : header.split(";")) {
                String c = part.trim();
                if (c.startsWith("sv_session=")) return c.substring(11);
            }
        return null;
    }

    private static Store.User currentUser(HttpExchange ex) {
        String t = token(ex);
        Session s = t == null ? null : sessions.get(t);
        if (s == null || s.expires() < System.currentTimeMillis()) return null;
        return store.users.get(s.email());
    }

    private static Store.Product product(Map<String, String> m) {
        var p = store.products.get((int) clamp(m.get("id"), 0, Integer.MAX_VALUE, 0));
        if (p == null) throw new ApiError(404, "Product not found");
        return p;
    }

    private static long clamp(String v, long min, long max, long fallback) {
        try { return Math.max(min, Math.min(max, Long.parseLong(v))); }
        catch (NumberFormatException e) { return fallback; }
    }

    static String optional(Map<String, String> m, String key, int max) {
        String v = m.getOrDefault(key, "").replaceAll("[\\t\\r\\n]+", " ").trim();
        if (v.length() > max) throw new ApiError(400, key + " is too long (max " + max + ")");
        return v;
    }

    private static String text(Map<String, String> m, String key, int max) {
        String v = optional(m, key, max);
        if (v.isEmpty() || v.startsWith("#")) throw new ApiError(400, "Enter a valid " + key);
        return v;
    }

    private static String email(Map<String, String> m) {
        String v = text(m, "email", 100).toLowerCase(Locale.ROOT);
        if (!v.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new ApiError(400, "Enter a valid email");
        return v;
    }

    private static String password(Map<String, String> m, String key) {
        String v = m.getOrDefault(key, "");
        if (v.length() < 8 || v.length() > 100) throw new ApiError(400, "Password must be at least 8 characters");
        return v;
    }

    static double number(Map<String, String> m, String key, double min, double max, boolean whole) {
        double v;
        try { v = Double.parseDouble(m.getOrDefault(key, "")); }
        catch (NumberFormatException e) { throw new ApiError(400, "Enter a number for " + key); }
        if (!(v >= min && v <= max) || (whole && v != Math.floor(v))) throw new ApiError(400, "Invalid value for " + key);
        return v;
    }

    private static Map<String, String> parse(String s) {
        Map<String, String> m = new HashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String pair : s.split("&")) {
            String[] kv = pair.split("=", 2);
            try {
                m.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
            } catch (IllegalArgumentException e) {
                throw new ApiError(400, "Bad request");
            }
        }
        return m;
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().set("Location", to);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(302, -1);
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        send(ex, status, "application/json; charset=utf-8", Json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(status, data.length);
        ex.getResponseBody().write(data);
    }
}
