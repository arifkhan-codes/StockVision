import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;

/** CSV import. The whole file is checked first; nothing changes if any row is wrong. */
final class Importer {
    private static final int MAX_ROWS = 20_000;

    record Row(int line, Map<String, String> values) {}

    static Map<String, Object> products(Store s, String csv) throws IOException {
        List<Row> rows = rows(csv, "sku", "name", "category", "supplier", "cost", "price", "safety", "leadDays", "stock");
        List<Runnable> changes = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int added = 0, updated = 0;
        for (Row r : rows) {
            try {
                String sku = r.values().get("sku").trim().toUpperCase(Locale.ROOT);
                if (!seen.add(sku)) throw new Main.ApiError(400, "SKU " + sku + " is repeated in the file");
                Store.Product old = find(s, sku);
                changes.add(Main.prepareProduct(old, r.values()));
                if (old == null) added++; else updated++;
            } catch (Main.ApiError e) {
                errors.add("Row " + r.line() + ": " + e.getMessage());
            }
        }
        reject(errors);
        s.backup();
        changes.forEach(Runnable::run);
        s.save();
        return Json.obj("message", added + " products added, " + updated + " updated (stock of existing products is unchanged).");
    }

    /** history = true: old records from before the product was added, current stock stays the same. */
    static Map<String, Object> movements(Store s, String csv, boolean history) throws IOException {
        record Entry(int line, Store.Product p, String type, int qty, LocalDate date, String note) {}
        List<Entry> entries = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Row r : rows(csv, "date", "sku", "type", "qty")) {
            try {
                var v = r.values();
                Store.Product p = find(s, v.get("sku").trim().toUpperCase(Locale.ROOT));
                if (p == null) throw new Main.ApiError(400, "SKU " + v.get("sku") + " not found. Import products first");
                String type = v.get("type").trim().toUpperCase(Locale.ROOT);
                if (!type.equals("IN") && !type.equals("OUT")) throw new Main.ApiError(400, "type must be IN or OUT");
                int qty = (int) Main.number(v, "qty", 1, 1_000_000, true);
                LocalDate date = date(v.get("date").trim());
                if (date.isAfter(LocalDate.now())) throw new Main.ApiError(400, "Date cannot be in the future");
                if (history && !date.isBefore(p.created))
                    throw new Main.ApiError(400, "Old history must be dated before " + p.created + " for " + p.sku);
                if (!history && date.isBefore(p.created))
                    throw new Main.ApiError(400, "Date is before " + p.created + ". Choose 'Old history' for this file");
                entries.add(new Entry(r.line(), p, type, qty, date, Main.optional(v, "note", 100)));
            } catch (Main.ApiError e) {
                errors.add("Row " + r.line() + ": " + e.getMessage());
            }
        }
        reject(errors);
        // Oldest first; on the same date stock in is applied before stock out.
        entries.sort(Comparator.comparing(Entry::date).thenComparing(Entry::type));
        if (!history) {
            Map<Integer, List<Entry>> byProduct = new LinkedHashMap<>();
            for (Entry e : entries) byProduct.computeIfAbsent(e.p().id, k -> new ArrayList<>()).add(e);
            for (var list : byProduct.values()) {
                Store.Product p = list.get(0).p();
                // Replay existing and new entries by date so stock never drops below zero.
                TreeMap<LocalDate, Integer> net = new TreeMap<>();
                int existing = 0;
                for (var m : s.movements)
                    if (m.productId() == p.id) {
                        int q = m.type().equals("IN") ? m.qty() : -m.qty();
                        net.merge(m.date(), q, Integer::sum);
                        existing += q;
                    }
                for (Entry e : list) net.merge(e.date(), e.type().equals("IN") ? e.qty() : -e.qty(), Integer::sum);
                long balance = p.stock - existing;
                for (var day : net.entrySet()) {
                    balance += day.getValue();
                    if (balance < 0 && !day.getKey().isBefore(list.get(0).date())) {
                        errors.add(p.sku + ": stock would go below zero on " + day.getKey());
                        break;
                    }
                }
            }
            reject(errors);
        }
        s.backup();
        for (Entry e : entries) {
            if (history) {
                // The stock already existed before the product was added, so drop the opening entry.
                s.movements.removeIf(m -> m.productId() == e.p().id && m.note().equals("Opening stock"));
            } else {
                e.p().stock += e.type().equals("IN") ? e.qty() : -e.qty();
            }
        }
        for (Entry e : entries) {
            s.addMovement(e.p().id, e.type(), e.qty(), e.date(), e.note());
            if (e.date().isBefore(e.p().created)) e.p().created = e.date();
        }
        s.save();
        return Json.obj("message", entries.size() + " entries imported. "
                + (history ? "Current stock is unchanged." : "Stock has been updated."));
    }

    private static Store.Product find(Store s, String sku) {
        for (var p : s.products.values()) if (p.sku.equals(sku)) return p;
        return null;
    }

    private static void reject(List<String> errors) {
        if (errors.isEmpty()) return;
        String more = errors.size() > 8 ? "\n...and " + (errors.size() - 8) + " more" : "";
        throw new Main.ApiError(400, "Nothing was imported. Fix these rows:\n"
                + String.join("\n", errors.subList(0, Math.min(8, errors.size()))) + more);
    }

    private static LocalDate date(String v) {
        for (String pattern : new String[] {"uuuu-M-d", "d-M-uuuu", "d/M/uuuu"}) {
            try {
                return LocalDate.parse(v, DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));
            } catch (java.time.format.DateTimeParseException ignored) {
                // try the next format
            }
        }
        throw new Main.ApiError(400, "Date '" + v + "' is not valid. Use DD-MM-YYYY or YYYY-MM-DD");
    }

    private static List<Row> rows(String csv, String... required) {
        if (csv.startsWith("﻿")) csv = csv.substring(1);
        String head = csv.split("\\R", 2)[0];
        char sep = head.indexOf('\t') >= 0 ? '\t' : head.indexOf(';') >= 0 && head.indexOf(',') < 0 ? ';' : ',';
        List<List<String>> table = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c != '"') cell.append(c);
                else if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = false;
            } else if (c == '"' && cell.length() == 0) quoted = true;
            else if (c == sep) { row.add(cell.toString()); cell.setLength(0); }
            else if (c == '\n') { row.add(cell.toString()); cell.setLength(0); table.add(row); row = new ArrayList<>(); }
            else if (c != '\r') cell.append(c);
        }
        if (quoted) throw new Main.ApiError(400, "The file has an unclosed quote");
        if (cell.length() > 0 || !row.isEmpty()) { row.add(cell.toString()); table.add(row); }
        if (table.isEmpty()) throw new Main.ApiError(400, "The file is empty");
        List<String> headers = table.get(0).stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).toList();
        for (String name : required)
            if (!headers.contains(name.toLowerCase(Locale.ROOT)))
                throw new Main.ApiError(400, "Column '" + name + "' is missing. Download the template and use its headings");
        List<String> keys = new ArrayList<>(List.of(required));
        keys.add("note");
        List<Row> out = new ArrayList<>();
        for (int i = 1; i < table.size(); i++) {
            List<String> r = table.get(i);
            if (r.stream().allMatch(String::isBlank)) continue;
            Map<String, String> values = new HashMap<>();
            for (String key : keys) {
                int at = headers.indexOf(key.toLowerCase(Locale.ROOT));
                values.put(key, at >= 0 && at < r.size() ? r.get(at).trim() : "");
            }
            out.add(new Row(i + 1, values));
        }
        if (out.isEmpty()) throw new Main.ApiError(400, "The file has no data rows");
        if (out.size() > MAX_ROWS) throw new Main.ApiError(400, "Maximum " + MAX_ROWS + " rows per file");
        return out;
    }
}
