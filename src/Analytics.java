import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Inventory calculations: velocity, shortage, turnover and demand forecast. */
final class Analytics {
    static Map<String, Object> report(Store s, int days) {
        LocalDate today = LocalDate.now(), from = today.minusDays(days - 1);
        Map<Integer, List<Store.Movement>> byProduct = new HashMap<>();
        for (var m : s.movements) byProduct.computeIfAbsent(m.productId(), k -> new ArrayList<>()).add(m);

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, double[]> categories = new TreeMap<>(); // stock value, cogs, average value, revenue
        double[] outDaily = new double[days], inDaily = new double[days];
        double totalValue = 0, totalCogs = 0, totalAvgValue = 0, revenue = 0;
        int units = 0, low = 0, out = 0;

        for (var p : s.products.values()) {
            int[] net = new int[days];
            int sold = 0;
            LocalDate lastSale = null;
            for (var m : byProduct.getOrDefault(p.id, List.of())) {
                boolean isOut = m.type().equals("OUT");
                if (isOut && (lastSale == null || m.date().isAfter(lastSale))) lastSale = m.date();
                if (m.date().isBefore(from) || m.date().isAfter(today)) continue;
                int i = (int) ChronoUnit.DAYS.between(from, m.date());
                net[i] += isOut ? -m.qty() : m.qty();
                if (isOut) { sold += m.qty(); outDaily[i] += m.qty(); } else inDaily[i] += m.qty();
            }
            // Only count days on which the product existed.
            int first = (int) Math.max(0, Math.min(days - 1, ChronoUnit.DAYS.between(from, p.created)));
            int active = days - first;
            long running = p.stock;
            double stockSum = 0;
            for (int i = days - 1; i >= first; i--) { stockSum += Math.max(0, running); running -= net[i]; }
            double avgStock = stockSum / active;
            double daily = (double) sold / active;
            double cogs = sold * p.cost, avgValue = avgStock * p.cost;
            double turnover = avgValue > 0 ? cogs / avgValue * 365 / active : 0;
            String speed = sold == 0 ? "Dead" : turnover >= 15 ? "Fast" : turnover <= 8 ? "Slow" : "Medium";
            int reorderPoint = (int) Math.ceil(daily * p.leadDays) + p.safety;
            String status = p.stock <= 0 ? "Out of Stock" : p.stock <= reorderPoint ? "Low Stock" : "Healthy";
            int suggested = status.equals("Healthy") ? 0 : Math.max(0, (int) Math.ceil(daily * (p.leadDays + 30)) + p.safety - p.stock);
            if (status.equals("Out of Stock")) out++;
            if (status.equals("Low Stock")) low++;

            totalValue += p.stock * p.cost; totalCogs += cogs; totalAvgValue += avgValue * active / days;
            revenue += sold * p.price; units += sold;
            double[] c = categories.computeIfAbsent(p.category, k -> new double[4]);
            c[0] += p.stock * p.cost; c[1] += cogs; c[2] += avgValue * active / days; c[3] += sold * p.price;

            rows.add(Json.obj("id", p.id, "sku", p.sku, "name", p.name, "category", p.category, "supplier", p.supplier,
                    "cost", p.cost, "price", p.price, "stock", p.stock, "safety", p.safety, "leadDays", p.leadDays,
                    "sold", sold, "avgDaily", daily, "avgStock", avgStock, "cogs", cogs, "revenue", sold * p.price,
                    "turnover", turnover, "daysInventory", turnover > 0 ? 365 / turnover : null,
                    "daysCover", daily > 0 ? p.stock / daily : null, "speed", speed, "status", status,
                    "reorderPoint", reorderPoint, "shortage", Math.max(0, reorderPoint - p.stock),
                    "suggested", suggested, "reorderCost", suggested * p.cost,
                    "stockValue", p.stock * p.cost, "lastSale", lastSale == null ? null : lastSale.toString()));
        }

        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 0; i < days; i++)
            trend.add(Json.obj("date", from.plusDays(i).toString(), "sold", (int) outDaily[i], "received", (int) inDaily[i]));
        List<Map<String, Object>> cats = new ArrayList<>();
        for (var e : categories.entrySet()) {
            double[] c = e.getValue();
            cats.add(Json.obj("category", e.getKey(), "stockValue", c[0], "revenue", c[3],
                    "turnover", c[2] > 0 ? c[1] / c[2] * 365 / days : 0));
        }
        return Json.obj("days", days, "products", rows, "trend", trend, "categories", cats,
                "summary", Json.obj("products", s.products.size(), "stockValue", totalValue, "unitsSold", units,
                        "revenue", revenue, "lowStock", low, "outOfStock", out,
                        "turnover", totalAvgValue > 0 ? totalCogs / totalAvgValue * 365 / days : 0));
    }

    /** Holt linear trend smoothing on weekly demand, with a 4 week back test. */
    static Map<String, Object> forecast(Store s, Store.Product p, int weeks) {
        LocalDate today = LocalDate.now(), yesterday = today.minusDays(1);
        // Today is incomplete, so history ends yesterday. Only full weeks since creation are used.
        int n = (int) Math.max(0, Math.min(25, (ChronoUnit.DAYS.between(p.created, yesterday) + 1) / 7));
        double[] y = new double[n];
        for (var m : s.movements) {
            if (m.productId() != p.id || !m.type().equals("OUT") || m.date().isAfter(yesterday)) continue;
            long ago = ChronoUnit.DAYS.between(m.date(), yesterday);
            if (ago / 7 < n) y[n - 1 - (int) (ago / 7)] += m.qty();
        }
        List<Map<String, Object>> history = new ArrayList<>(), future = new ArrayList<>();
        for (int i = 0; i < n; i++)
            history.add(Json.obj("week", yesterday.minusDays(7L * (n - 1 - i) + 6).toString(), "units", (int) y[i]));
        if (n < 4) return Json.obj("enough", false, "history", history, "forecast", future);

        double[] fit = holt(y, n);
        double error = 0;
        for (int i = 1; i < n; i++) {
            double[] h = holt(y, i);
            error += Math.pow(y[i] - Math.max(0, h[0] + h[1]), 2);
        }
        double rmse = Math.sqrt(error / (n - 1));
        Double accuracy = null;
        if (n >= 8) {
            double[] h = holt(y, n - 4);
            double abs = 0, actual = 0;
            for (int k = 1; k <= 4; k++) { abs += Math.abs(y[n - 5 + k] - Math.max(0, h[0] + h[1] * k)); actual += y[n - 5 + k]; }
            if (actual > 0) accuracy = Math.max(0, 100 - abs / actual * 100);
        }
        double total = 0;
        for (int k = 1; k <= weeks; k++) {
            double v = Math.max(0, fit[0] + fit[1] * k), band = 1.28 * rmse * Math.sqrt(1 + 0.15 * (k - 1));
            total += v;
            future.add(Json.obj("week", today.plusDays(7L * (k - 1)).toString(), "units", v,
                    "low", Math.max(0, v - band), "high", v + band));
        }
        int needed = Math.max(0, (int) Math.ceil(total) + p.safety - p.stock);
        return Json.obj("enough", true, "history", history, "forecast", future, "total", (int) Math.round(total),
                "trendPerWeek", fit[1], "accuracy", accuracy, "stock", p.stock, "safety", p.safety, "recommended", needed);
    }

    /** Returns level and trend after smoothing the first n values. */
    private static double[] holt(double[] y, int n) {
        double level = y[0], trend = 0, a = 0.4, b = 0.2;
        for (int i = 1; i < n; i++) {
            double previous = level;
            level = a * y[i] + (1 - a) * (level + trend);
            trend = b * (level - previous) + (1 - b) * trend;
        }
        return new double[] {level, trend};
    }
}
