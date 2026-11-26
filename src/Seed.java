import java.time.LocalDate;
import java.util.Random;

/** Creates sample products with 180 days of stock movement history. */
final class Seed {
    static void fill(Store s) {
        // sku, name, category, supplier, cost, price, avg daily sales, weekly trend %, safety stock, lead days, final state
        Object[][] rows = {
            {"EL-001", "Wireless Mouse", "Electronics", "TechSource India", 320, 599, 9.0, 0.8, 30, 7, "ok"},
            {"EL-002", "Mechanical Keyboard", "Electronics", "TechSource India", 1450, 2499, 4.0, 1.2, 15, 10, "low"},
            {"EL-003", "USB-C Charger 65W", "Electronics", "VoltEdge", 780, 1399, 7.0, 0.5, 25, 8, "ok"},
            {"EL-004", "Bluetooth Speaker", "Electronics", "VoltEdge", 1100, 1999, 2.5, -0.4, 10, 12, "ok"},
            {"EL-005", "27-inch Monitor", "Electronics", "ViewLine", 9800, 13999, 0.7, 0.3, 4, 15, "low"},
            {"EL-006", "VGA Cable", "Electronics", "ViewLine", 90, 199, 0.15, -1.5, 5, 7, "over"},
            {"GR-001", "Basmati Rice 5kg", "Grocery", "FreshFarm Traders", 410, 549, 14.0, 0.2, 60, 5, "ok"},
            {"GR-002", "Sunflower Oil 1L", "Grocery", "FreshFarm Traders", 112, 145, 18.0, 0.4, 80, 5, "out"},
            {"GR-003", "Green Tea 100 Bags", "Grocery", "Hill Leaf Co", 180, 299, 3.0, 0.9, 12, 9, "ok"},
            {"GR-004", "Rock Salt 1kg", "Grocery", "FreshFarm Traders", 38, 65, 1.2, 0.0, 20, 6, "over"},
            {"ST-001", "A4 Paper Ream", "Stationery", "PaperKraft", 210, 299, 11.0, 0.1, 40, 6, "ok"},
            {"ST-002", "Gel Pen Pack of 10", "Stationery", "PaperKraft", 60, 120, 8.0, 0.3, 30, 6, "low"},
            {"ST-003", "Spiral Notebook", "Stationery", "PaperKraft", 45, 85, 6.0, 0.6, 30, 6, "ok"},
            {"ST-004", "Fax Roll", "Stationery", "OldLine Supplies", 55, 99, 0.0, 0.0, 5, 10, "over"},
            {"HM-001", "Steel Water Bottle", "Home", "HomeCraft", 230, 449, 5.0, 1.5, 20, 9, "ok"},
            {"HM-002", "LED Bulb 9W", "Home", "VoltEdge", 55, 110, 12.0, 0.2, 50, 7, "ok"},
            {"HM-003", "Room Heater", "Home", "HomeCraft", 1350, 2199, 1.8, 6.0, 12, 14, "low"},
            {"HM-004", "Table Fan", "Home", "HomeCraft", 1200, 1850, 1.5, -5.0, 6, 14, "over"},
            {"FS-001", "Cotton T-Shirt", "Fashion", "UrbanWeave", 210, 449, 6.5, 0.1, 25, 11, "ok"},
            {"FS-002", "Winter Jacket", "Fashion", "UrbanWeave", 1100, 2299, 2.0, 5.0, 10, 18, "ok"},
            {"FS-003", "Sports Socks 3 Pack", "Fashion", "UrbanWeave", 90, 199, 4.0, 0.0, 20, 11, "ok"},
            {"FS-004", "Leather Belt", "Fashion", "UrbanWeave", 260, 599, 0.4, -0.3, 8, 11, "ok"},
            {"PC-001", "Hand Sanitizer 500ml", "Personal Care", "CarePlus", 85, 160, 2.2, -2.0, 15, 6, "over"},
            {"PC-002", "Herbal Shampoo", "Personal Care", "CarePlus", 150, 275, 5.5, 0.4, 20, 6, "out"},
        };
        Random r = new Random(42);
        LocalDate today = LocalDate.now(), start = today.minusDays(179);
        for (Object[] row : rows) {
            var p = new Store.Product();
            p.sku = (String) row[0]; p.name = (String) row[1]; p.category = (String) row[2]; p.supplier = (String) row[3];
            p.cost = (Integer) row[4]; p.price = (Integer) row[5];
            double daily = (Double) row[6], trend = (Double) row[7] / 100;
            p.safety = (Integer) row[8]; p.leadDays = (Integer) row[9];
            String state = (String) row[10];
            p.created = start;
            s.addProduct(p);
            int stock = (int) Math.ceil(daily * 30) + p.safety + (state.equals("over") ? 140 : 0);
            s.addMovement(p.id, "IN", stock, start, "Opening stock");
            for (int d = 0; d < 180; d++) {
                LocalDate date = start.plusDays(d);
                double mean = daily * Math.max(0.1, 1 + trend * (d - 90) / 7.0);
                if (date.getDayOfWeek().getValue() >= 6) mean *= 1.25;
                int sold = (int) Math.max(0, Math.round(mean + r.nextGaussian() * Math.sqrt(mean)));
                boolean ending = d > 180 - 25 && !state.equals("ok");
                if (!ending && stock < daily * (p.leadDays + 5) + p.safety) {
                    int in = (int) Math.ceil(daily * 30);
                    if (in > 0) { s.addMovement(p.id, "IN", in, date, "Supplier restock"); stock += in; }
                }
                sold = Math.min(sold, stock);
                if (sold > 0) { s.addMovement(p.id, "OUT", sold, date, "Sales"); stock -= sold; }
            }
            // Shape the closing position so the demo shows low and out of stock cases.
            int target = state.equals("out") ? 0 : state.equals("low") ? Math.max(1, p.safety / 2) : -1;
            if (state.equals("ok")) target = Math.max(stock, (int) Math.ceil(daily * (p.leadDays + 12)) + p.safety);
            if (target >= 0 && target != stock) {
                s.addMovement(p.id, target > stock ? "IN" : "OUT", Math.abs(target - stock), today,
                        target > stock ? "Supplier restock" : "Bulk order");
                stock = target;
            }
            p.stock = stock;
        }
    }
}
