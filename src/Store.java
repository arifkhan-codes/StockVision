import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.InvalidKeySpecException;
import java.time.LocalDate;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** File based data store. Data is saved as tab separated files inside the data folder. */
final class Store {
    static final class User {
        String name, email, salt, hash;
        User(String name, String email, String salt, String hash) { this.name = name; this.email = email; this.salt = salt; this.hash = hash; }
    }

    static final class Product {
        int id, stock, safety, leadDays;
        String sku, name, category, supplier;
        double cost, price;
        LocalDate created;
    }

    record Movement(int id, int productId, String type, int qty, LocalDate date, String note) {}

    final Map<String, User> users = new LinkedHashMap<>();
    final Map<Integer, Product> products = new LinkedHashMap<>();
    final List<Movement> movements = new ArrayList<>();
    final List<String[]> messages = new ArrayList<>();
    private int nextProductId = 1, nextMovementId = 1;
    private final Path dir;

    Store(Path dir) throws IOException {
        this.dir = dir;
        Files.createDirectories(dir);
        if (Files.exists(dir.resolve("products.tsv"))) load();
        else {
            addUser("Demo Admin", "demo@stockvision.com", "demo1234");
            Seed.fill(this);
            save();
        }
    }

    void addUser(String name, String email, String password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String s = Base64.getEncoder().encodeToString(salt);
        users.put(email, new User(name, email, s, hash(password, s)));
    }

    static String hash(String password, String salt) {
        try {
            var spec = new PBEKeySpec(password.toCharArray(), Base64.getDecoder().decode(salt), 120_000, 256);
            return Base64.getEncoder().encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean passwordMatches(User u, String password) {
        return MessageDigest.isEqual(u.hash.getBytes(), hash(password, u.salt).getBytes());
    }

    Product addProduct(Product p) {
        p.id = nextProductId++;
        products.put(p.id, p);
        return p;
    }

    void addMovement(int productId, String type, int qty, LocalDate date, String note) {
        movements.add(new Movement(nextMovementId++, productId, type, qty, date, note));
    }

    void deleteProduct(int id) {
        products.remove(id);
        movements.removeIf(m -> m.productId() == id);
    }

    /** Copies the current data files to data/backup before a bulk change. */
    void backup() throws IOException {
        Path to = dir.resolve("backup-" + System.currentTimeMillis());
        Files.createDirectories(to);
        for (String name : new String[] {"products.tsv", "movements.tsv"})
            if (Files.exists(dir.resolve(name))) Files.copy(dir.resolve(name), to.resolve(name));
    }

    void save() throws IOException {
        List<String> u = new ArrayList<>(), p = new ArrayList<>(), m = new ArrayList<>(), c = new ArrayList<>();
        for (User x : users.values()) u.add(line(x.name, x.email, x.salt, x.hash));
        p.add(line("#next", nextProductId, nextMovementId));
        for (Product x : products.values())
            p.add(line(x.id, x.sku, x.name, x.category, x.supplier, x.cost, x.price, x.stock, x.safety, x.leadDays, x.created));
        for (Movement x : movements) m.add(line(x.id(), x.productId(), x.type(), x.qty(), x.date(), x.note()));
        for (String[] x : messages) c.add(line((Object[]) x));
        write("users.tsv", u);
        write("movements.tsv", m);
        write("messages.tsv", c);
        write("products.tsv", p);
    }

    private void load() throws IOException {
        for (String[] f : read("users.tsv")) users.put(f[1], new User(f[0], f[1], f[2], f[3]));
        for (String[] f : read("products.tsv")) {
            if (f[0].equals("#next")) {
                nextProductId = Integer.parseInt(f[1]);
                nextMovementId = Integer.parseInt(f[2]);
                continue;
            }
            Product p = new Product();
            p.id = Integer.parseInt(f[0]); p.sku = f[1]; p.name = f[2]; p.category = f[3]; p.supplier = f[4];
            p.cost = Double.parseDouble(f[5]); p.price = Double.parseDouble(f[6]);
            p.stock = Integer.parseInt(f[7]); p.safety = Integer.parseInt(f[8]); p.leadDays = Integer.parseInt(f[9]);
            p.created = LocalDate.parse(f[10]);
            products.put(p.id, p);
        }
        for (String[] f : read("movements.tsv"))
            movements.add(new Movement(Integer.parseInt(f[0]), Integer.parseInt(f[1]), f[2], Integer.parseInt(f[3]), LocalDate.parse(f[4]), f[5]));
        messages.addAll(read("messages.tsv"));
    }

    private static String line(Object... fields) {
        StringJoiner j = new StringJoiner("\t");
        for (Object f : fields) j.add(String.valueOf(f).replaceAll("[\\t\\r\\n]+", " "));
        return j.toString();
    }

    private List<String[]> read(String name) throws IOException {
        Path f = dir.resolve(name);
        List<String[]> out = new ArrayList<>();
        if (Files.exists(f))
            for (String l : Files.readAllLines(f, StandardCharsets.UTF_8))
                if (!l.isEmpty()) out.add(l.split("\t", -1));
        return out;
    }

    private void write(String name, List<String> lines) throws IOException {
        Path tmp = dir.resolve(name + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }
}
