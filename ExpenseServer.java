import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;

public class ExpenseServer {
    private static final String CSV_FILE = "expenses.csv";
    private static final int PORT = 8080;

    public static void main(String[] args) throws IOException {
        // Create CSV file if it doesn't exist
        createCsvFileIfNotExists();
        
        // Create HTTP server
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        
        // Set up context handlers
        server.createContext("/", new StaticFileHandler());
        server.createContext("/api/transactions", new TransactionsHandler());
        
        server.setExecutor(null);
        server.start();
        
        System.out.println("Expense Calculator Server started on http://localhost:" + PORT);
        System.out.println("CSV file: " + new File(CSV_FILE).getAbsolutePath());
    }
    
    private static void createCsvFileIfNotExists() throws IOException {
        File csvFile = new File(CSV_FILE);
        if (!csvFile.exists()) {
            try (FileWriter writer = new FileWriter(csvFile)) {
                writer.write("id,type,description,amount,category,date\n");
            }
            System.out.println("Created new CSV file: " + csvFile.getAbsolutePath());
        }
    }
    
    // Handler for static files (HTML, CSS, JS)
    static class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/")) {
                path = "/index.html";
            }
            
            // Try to read the file
            InputStream inputStream = getClass().getResourceAsStream(path);
            if (inputStream == null) {
                // File not found, return 404
                String response = "File not found: " + path;
                exchange.sendResponseHeaders(404, response.length());
                OutputStream os = exchange.getResponseBody();
                os.write(response.getBytes());
                os.close();
                return;
            }
            
            // Determine content type
            String contentType = "text/html";
            if (path.endsWith(".css")) {
                contentType = "text/css";
            } else if (path.endsWith(".js")) {
                contentType = "application/javascript";
            }
            
            // Read file content
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            int nRead;
            byte[] data = new byte[1024];
            while ((nRead = inputStream.read(data, 0, data.length)) != -1) {
                buffer.write(data, 0, nRead);
            }
            buffer.flush();
            byte[] response = buffer.toByteArray();
            
            // Send response
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, response.length);
            OutputStream os = exchange.getResponseBody();
            os.write(response);
            os.close();
        }
    }
    
    // Handler for transactions API
    static class TransactionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            
            // Set CORS headers
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE");
            exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
            
            if ("OPTIONS".equals(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            
            switch (method) {
                case "GET":
                    handleGetTransactions(exchange);
                    break;
                case "POST":
                    handlePostTransaction(exchange);
                    break;
                case "DELETE":
                    handleDeleteTransaction(exchange);
                    break;
                default:
                    sendErrorResponse(exchange, 405, "Method not allowed");
            }
        }
        
        private void handleGetTransactions(HttpExchange exchange) throws IOException {
            try {
                List<Map<String, String>> transactions = readTransactionsFromCsv();
                String jsonResponse = convertToJson(transactions);
                
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jsonResponse.length());
                OutputStream os = exchange.getResponseBody();
                os.write(jsonResponse.getBytes());
                os.close();
            } catch (Exception e) {
                sendErrorResponse(exchange, 500, "Error reading transactions: " + e.getMessage());
            }
        }
        
        private void handlePostTransaction(HttpExchange exchange) throws IOException {
            try {
                // Read request body
                InputStream requestBody = exchange.getRequestBody();
                String body = new String(requestBody.readAllBytes());
                
                // Parse JSON (simple parsing for this example)
                Map<String, String> transaction = parseJson(body);
                
                // Add ID and save to CSV
                transaction.put("id", String.valueOf(System.currentTimeMillis()));
                saveTransactionToCsv(transaction);
                
                String response = "{\"status\":\"success\",\"id\":\"" + transaction.get("id") + "\"}";
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length());
                OutputStream os = exchange.getResponseBody();
                os.write(response.getBytes());
                os.close();
            } catch (Exception e) {
                sendErrorResponse(exchange, 500, "Error saving transaction: " + e.getMessage());
            }
        }
        
        private void handleDeleteTransaction(HttpExchange exchange) throws IOException {
            try {
                String query = exchange.getRequestURI().getQuery();
                String id = query.substring(3); // Remove "id="
                
                deleteTransactionFromCsv(id);
                
                String response = "{\"status\":\"success\"}";
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length());
                OutputStream os = exchange.getResponseBody();
                os.write(response.getBytes());
                os.close();
            } catch (Exception e) {
                sendErrorResponse(exchange, 500, "Error deleting transaction: " + e.getMessage());
            }
        }
        
        private void sendErrorResponse(HttpExchange exchange, int code, String message) throws IOException {
            String response = "{\"error\":\"" + message + "\"}";
            exchange.sendResponseHeaders(code, response.length());
            OutputStream os = exchange.getResponseBody();
            os.write(response.getBytes());
            os.close();
        }
        
        private List<Map<String, String>> readTransactionsFromCsv() throws IOException {
            List<Map<String, String>> transactions = new ArrayList<>();
            List<String> lines = Files.readAllLines(Paths.get(CSV_FILE));
            
            if (lines.size() <= 1) return transactions; // Only header or empty
            
            String[] headers = lines.get(0).split(",");
            
            for (int i = 1; i < lines.size(); i++) {
                String[] values = lines.get(i).split(",");
                Map<String, String> transaction = new HashMap<>();
                for (int j = 0; j < headers.length && j < values.length; j++) {
                    transaction.put(headers[j], values[j]);
                }
                transactions.add(transaction);
            }
            
            return transactions;
        }
        
        private void saveTransactionToCsv(Map<String, String> transaction) throws IOException {
            String line = String.format("%s,%s,%s,%s,%s,%s\n",
                transaction.get("id"),
                transaction.get("type"),
                escapeCsv(transaction.get("description")),
                transaction.get("amount"),
                transaction.get("category"),
                transaction.get("date"));
            
            Files.write(Paths.get(CSV_FILE), line.getBytes(), StandardOpenOption.APPEND);
        }
        
        private void deleteTransactionFromCsv(String id) throws IOException {
            List<String> lines = Files.readAllLines(Paths.get(CSV_FILE));
            List<String> newLines = new ArrayList<>();
            newLines.add(lines.get(0)); // Keep header
            
            for (int i = 1; i < lines.size(); i++) {
                String[] values = lines.get(i).split(",");
                if (values.length > 0 && !values[0].equals(id)) {
                    newLines.add(lines.get(i));
                }
            }
            
            Files.write(Paths.get(CSV_FILE), newLines);
        }
        
        private String escapeCsv(String value) {
            if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
                return "\"" + value.replace("\"", "\"\"") + "\"";
            }
            return value;
        }
        
        private String convertToJson(List<Map<String, String>> transactions) {
            StringBuilder json = new StringBuilder("[");
            for (int i = 0; i < transactions.size(); i++) {
                Map<String, String> transaction = transactions.get(i);
                json.append("{");
                int count = 0;
                for (Map.Entry<String, String> entry : transaction.entrySet()) {
                    json.append("\"").append(entry.getKey()).append("\":\"")
                        .append(entry.getValue().replace("\"", "\\\"")).append("\"");
                    if (++count < transaction.size()) {
                        json.append(",");
                    }
                }
                json.append("}");
                if (i < transactions.size() - 1) {
                    json.append(",");
                }
            }
            json.append("]");
            return json.toString();
        }
        
        private Map<String, String> parseJson(String json) {
            Map<String, String> result = new HashMap<>();
            // Simple JSON parsing - remove braces and split by commas
            json = json.replace("{", "").replace("}", "").replace("\"", "");
            String[] pairs = json.split(",");
            for (String pair : pairs) {
                String[] keyValue = pair.split(":", 2);
                if (keyValue.length == 2) {
                    result.put(keyValue[0].trim(), keyValue[1].trim());
                }
            }
            return result;
        }
    }
}