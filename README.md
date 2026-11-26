# StockVision – Inventory Analytics System

## Requirements
JDK 17 or newer (`java -version` and `javac -version` must both work). Nothing else: no Maven, npm or database.

## Run
1. Unzip the file.
2. Windows: double-click `run.bat`. Mac/Linux: run `sh run.sh` inside the folder.
3. Open http://localhost:8080
4. Log in with `demo@stockvision.com` / `demo1234`, or sign up.

Stop with Ctrl+C. Use another port: `set PORT=9090` (Windows CMD) or `PORT=9090 sh run.sh`.

### IntelliJ / Eclipse / VS Code
Open the folder, mark `src` as the source folder, run `Main`. The working directory must be the project folder.

### Phone or tablet
Keep both devices on the same Wi-Fi and open `http://<your-computer-IP>:8080` (find the IP with `ipconfig`).
Allow Java in the firewall if asked, on private networks only. The connection is plain HTTP, so do not use real passwords.

## Features
- Home page, sign up, log in, log out; dashboard is blocked without login
- Dashboard, product add/edit/delete, stock in/out
- Fast/slow movers, shortage analysis with reorder quantity, turnover, demand forecast
- CSV reports, print, profile and password change, contact form

## Import your own data (CSV)
1. Open **Import data** and use **Delete all data** to remove the samples.
2. Download the products template, fill it in Excel, save as CSV and upload.
3. For past sales, download the sales template and upload with **Old history**. Dates must be before the day the products were added. Put all history for a product in one file.
4. For later sales use **New entries**, or record them on the Stock movements page. Do not upload the same file twice.

.xlsx files are not accepted; save as CSV. A file with any wrong row is rejected completely.
Before an import or delete, a copy is saved in `data/backup-<number>`. To restore, stop the server and copy those two files into `data`.

## Calculations
- Turnover = cost of goods sold / average inventory value, annualised
- Movement: Fast >= 15, Slow <= 8, Dead = no sales, otherwise Medium
- Reorder point = average daily sales x lead time + safety stock
- Suggested order = average daily sales x (lead time + 30) + safety stock - current stock
- Forecast = Holt linear trend smoothing on weekly sales (alpha 0.4, beta 0.2)

## Data
Saved in the `data` folder (created on first run with sample data). Delete it to reset.
All accounts share one inventory. Sessions are in memory, so log in again after a server restart.
Contact form messages are saved to `data/messages.tsv`.

## Structure
- `src/Main.java` server, API, login
- `src/Store.java` file storage and password hashing
- `src/Analytics.java` calculations
- `src/Seed.java` sample data
- `src/Json.java` JSON output
- `src/Importer.java` CSV import
- `web/` HTML, CSS, JavaScript

## Common errors
- `javac is not recognized`: install a JDK and add its `bin` folder to PATH, then reopen the terminal.
- Port already in use: close the earlier window or change PORT.
