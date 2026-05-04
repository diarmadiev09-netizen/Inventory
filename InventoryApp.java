import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;
import java.net.URL;
import javax.imageio.ImageIO;
import java.net.URLEncoder;

public class InventoryApp extends JFrame {
    private static final String URL = "jdbc:postgresql://localhost:5432/inventory_db";
    private static final String USER = "postgres";
    private static final String PASSWORD = "MS_Skyline";
    private static final String IMAGE_DIR = "item_images/"; // Local folder for images

    private String currentUser;
    private String userRole;
    private File selectedImageFile = null; // Holds the image before saving

    private JTable table;
    private DefaultTableModel tableModel;
    private DefaultTableModel logModel;
    private TableRowSorter<DefaultTableModel> sorter;
    private JTextField nameField, priceField, qtyField, catField, searchField;
    private JLabel statusLabel, imagePreviewLabel, lblSelectedImage;
    private JButton addBtn, deleteBtn, binBtn;

    private DashboardPanel dashboardPanel;

    public InventoryApp(String username, String role) {
        this.currentUser = username;
        this.userRole = role;

        setTitle("WMS Enterprise - " + username + " (" + role + ")");
        setSize(1200, 750); // Made window slightly wider for the image panel
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        initDatabase();
        createImageDirectory();

        JTabbedPane tabs = new JTabbedPane();
        dashboardPanel = new DashboardPanel();

        tabs.addTab("📊 Dashboard", dashboardPanel);
        tabs.addTab("📦 Inventory Management", createInventoryPanel());
        tabs.addTab("📜 Activity History", createLogPanel());

        add(tabs);

        loadData();
        loadLogs();
    }

    private void createImageDirectory() {
        File dir = new File(IMAGE_DIR);
        if (!dir.exists()) dir.mkdirs();
    }

    private JPanel createInventoryPanel() {
        JPanel mainPanel = new JPanel(new BorderLayout(10, 10));

        // --- North: Search & Add ---
        JPanel northPanel = new JPanel(new BorderLayout());

        JPanel searchPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        searchPanel.add(new JLabel("🔍 Search:"));
        searchField = new JTextField(20);
        searchField.addKeyListener(new KeyAdapter() {
            public void keyReleased(KeyEvent e) {
                sorter.setRowFilter(RowFilter.regexFilter("(?i)" + searchField.getText()));
            }
        });
        searchPanel.add(searchField);
        northPanel.add(searchPanel, BorderLayout.NORTH);

        JPanel inputPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
        inputPanel.setBorder(BorderFactory.createTitledBorder("Quick Add Item"));

        nameField = new JTextField(8);
        priceField = new JTextField(5);
        qtyField = new JTextField(3);
        catField = new JTextField(7);

        JButton selectImgBtn = new JButton("📷 Image");
        lblSelectedImage = new JLabel("None");
        lblSelectedImage.setForeground(Color.GRAY);

        selectImgBtn.addActionListener(e -> chooseImage());

        addBtn = new JButton("Add Item");
        addBtn.setBackground(new Color(40, 167, 69));
        addBtn.setForeground(Color.WHITE);
        addBtn.addActionListener(e -> saveToDatabase());

        inputPanel.add(new JLabel("Name:")); inputPanel.add(nameField);
        inputPanel.add(new JLabel("Price:")); inputPanel.add(priceField);
        inputPanel.add(new JLabel("Qty:")); inputPanel.add(qtyField);
        inputPanel.add(new JLabel("Cat:")); inputPanel.add(catField);
        inputPanel.add(selectImgBtn); inputPanel.add(lblSelectedImage);
        inputPanel.add(addBtn);

        northPanel.add(inputPanel, BorderLayout.SOUTH);
        mainPanel.add(northPanel, BorderLayout.NORTH);

        // --- Center: Table ---
        tableModel = new DefaultTableModel(new String[]{"ID", "Name", "Price", "Stock", "Category", "Image Path"}, 0);
        table = new JTable(tableModel);
        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        // Hide the "Image Path" column from the user, we just need the data behind the scenes
        table.getColumnModel().getColumn(5).setMinWidth(0);
        table.getColumnModel().getColumn(5).setMaxWidth(0);
        table.getColumnModel().getColumn(5).setWidth(0);

        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean h, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, s, h, r, c);
                int modelRow = t.convertRowIndexToModel(r);
                int stock = (int) tableModel.getValueAt(modelRow, 3);
                if (!s) comp.setBackground(stock <= 5 ? new Color(255, 235, 156) : Color.WHITE);
                return comp;
            }
        });

        // Add Click Listener to show image
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && table.getSelectedRow() != -1) {
                int modelRow = table.convertRowIndexToModel(table.getSelectedRow());
                String imagePath = (String) tableModel.getValueAt(modelRow, 5);
                displayImage(imagePath);
            }
        });

        mainPanel.add(new JScrollPane(table), BorderLayout.CENTER);

        // --- East: Image Preview Panel ---
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setPreferredSize(new Dimension(250, 0));
        previewPanel.setBorder(BorderFactory.createTitledBorder("Product Image Preview"));

        imagePreviewLabel = new JLabel("Select an item", SwingConstants.CENTER);
        imagePreviewLabel.setForeground(Color.GRAY);
        previewPanel.add(imagePreviewLabel, BorderLayout.CENTER);

        mainPanel.add(previewPanel, BorderLayout.EAST);

        // --- South: Actions ---
        JPanel southPanel = new JPanel(new BorderLayout());
        JPanel bp = new JPanel();

        deleteBtn = new JButton("Delete Selected");
        deleteBtn.addActionListener(e -> deleteItem());

        binBtn = new JButton("Import Binary");
        binBtn.addActionListener(e -> processBinaryFile());

        // ---> NEW CODE: The QR Label Button <---
        JButton qrBtn = new JButton("🖨️ Print QR Label");
        qrBtn.setBackground(new Color(0, 123, 255)); // Professional Blue
        qrBtn.setForeground(Color.WHITE);
        qrBtn.addActionListener(e -> generateLabel());

        bp.add(deleteBtn);
        bp.add(binBtn);
        bp.add(qrBtn); // Add the new button to the panel

        statusLabel = new JLabel(" Total Value: $0.00 ");
        southPanel.add(bp, BorderLayout.CENTER);
        southPanel.add(statusLabel, BorderLayout.SOUTH);
        mainPanel.add(southPanel, BorderLayout.SOUTH);

        if(userRole.equals("STAFF")) {
            addBtn.setEnabled(false);
            deleteBtn.setEnabled(false);
            binBtn.setEnabled(false);
            selectImgBtn.setEnabled(false);
            // Staff ARE allowed to print labels, so we leave qrBtn enabled!
        }
        return mainPanel;
    }

    private JPanel createLogPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        logModel = new DefaultTableModel(new String[]{"User", "Action", "Details", "Time"}, 0);
        panel.add(new JScrollPane(new JTable(logModel)), BorderLayout.CENTER);
        return panel;
    }

    // --- IMAGE LOGIC ---
    private void chooseImage() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new FileNameExtensionFilter("Image Files", "jpg", "png", "jpeg"));
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            selectedImageFile = fileChooser.getSelectedFile();
            lblSelectedImage.setText(selectedImageFile.getName());
            lblSelectedImage.setForeground(new Color(40, 167, 69)); // Green meaning attached
        }
    }

    private void displayImage(String path) {
        if (path == null || path.isEmpty()) {
            imagePreviewLabel.setIcon(null);
            imagePreviewLabel.setText("No image available");
            return;
        }

        File imgFile = new File(path);
        if (imgFile.exists()) {
            ImageIcon icon = new ImageIcon(imgFile.getAbsolutePath());
            // Scale the image to fit the 250px panel cleanly
            Image img = icon.getImage();
            Image scaledImg = img.getScaledInstance(230, 230, Image.SCALE_SMOOTH);
            imagePreviewLabel.setIcon(new ImageIcon(scaledImg));
            imagePreviewLabel.setText(""); // Remove text
        } else {
            imagePreviewLabel.setIcon(null);
            imagePreviewLabel.setText("Image file missing");
        }
    }

    // --- DATABASE LOGIC ---
    private void initDatabase() {
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS products (id SERIAL PRIMARY KEY, name VARCHAR(100), price DECIMAL(10,2), quantity INTEGER, category VARCHAR(50))");
            // Auto-upgrade the table to include images if it doesn't have it yet
            stmt.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS image_path VARCHAR(255)");

            stmt.execute("CREATE TABLE IF NOT EXISTS users (id SERIAL PRIMARY KEY, username VARCHAR(50) UNIQUE, password VARCHAR(50), role VARCHAR(20))");
            stmt.execute("CREATE TABLE IF NOT EXISTS inventory_logs (id SERIAL PRIMARY KEY, username VARCHAR(50), action_type VARCHAR(20), details TEXT, log_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

            ResultSet rs = stmt.executeQuery("SELECT count(*) FROM users");
            if(rs.next() && rs.getInt(1) == 0) {
                stmt.execute("INSERT INTO users (username, password, role) VALUES ('admin', '1234', 'ADMIN'), ('worker', '1234', 'STAFF')");
            }
        } catch (SQLException e) { e.printStackTrace(); }
    }

    private void loadData() {
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD)) {
            ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM products ORDER BY id ASC");
            tableModel.setRowCount(0);
            double total = 0;
            while (rs.next()) {
                tableModel.addRow(new Object[]{
                        rs.getInt("id"), rs.getString("name"), rs.getDouble("price"),
                        rs.getInt("quantity"), rs.getString("category"), rs.getString("image_path")
                });
                total += (rs.getDouble("price") * rs.getInt("quantity"));
            }
            statusLabel.setText(String.format(" Warehouse Total Value: $%.2f", total));

            ResultSet chartRs = conn.createStatement().executeQuery("SELECT category, SUM(quantity) as total_qty FROM products GROUP BY category");
            Map<String, Integer> chartData = new HashMap<>();
            while (chartRs.next()) {
                String cat = chartRs.getString("category");
                chartData.put(cat == null ? "Uncategorized" : cat, chartRs.getInt("total_qty"));
            }
            dashboardPanel.updateData(chartData);
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void loadLogs() {
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
             ResultSet rs = conn.createStatement().executeQuery("SELECT * FROM inventory_logs ORDER BY log_time DESC")) {
            logModel.setRowCount(0);
            while (rs.next()) {
                logModel.addRow(new Object[]{rs.getString("username"), rs.getString("action_type"), rs.getString("details"), rs.getTimestamp("log_time")});
            }
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void logAction(String type, String details) {
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement("INSERT INTO inventory_logs (username, action_type, details) VALUES (?, ?, ?)")) {
            ps.setString(1, currentUser); ps.setString(2, type); ps.setString(3, details);
            ps.executeUpdate();
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void saveToDatabase() {
        String imagePath = null;

        // If user attached an image, copy it to our local folder
        if (selectedImageFile != null) {
            try {
                String extension = selectedImageFile.getName().substring(selectedImageFile.getName().lastIndexOf("."));
                String newFileName = "item_" + System.currentTimeMillis() + extension;
                Path destination = Paths.get(IMAGE_DIR + newFileName);
                Files.copy(selectedImageFile.toPath(), destination, StandardCopyOption.REPLACE_EXISTING);
                imagePath = destination.toString();
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Failed to save image.");
                return;
            }
        }

        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement("INSERT INTO products (name, price, quantity, category, image_path) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, nameField.getText());
            ps.setDouble(2, Double.parseDouble(priceField.getText()));
            ps.setInt(3, Integer.parseInt(qtyField.getText()));
            ps.setString(4, catField.getText());
            ps.setString(5, imagePath);
            ps.executeUpdate();

            // Inside saveToDatabase(), after ps.executeUpdate():
            logAction("ADD", "Added item: " + nameField.getText());

            // Reset fields
            selectedImageFile = null;
            lblSelectedImage.setText("None");
            lblSelectedImage.setForeground(Color.GRAY);

            loadData();
        } catch (Exception e) { JOptionPane.showMessageDialog(this, "Save Error. Check number formats."); }
    }

    private void deleteItem() {
        int row = table.getSelectedRow();
        if (row != -1) {
            int modelRow = table.convertRowIndexToModel(row);
            int id = (int) tableModel.getValueAt(modelRow, 0);
            String name = (String) tableModel.getValueAt(modelRow, 1);
            try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM products WHERE id = ?")) {
                ps.setInt(1, id); ps.executeUpdate();
                logAction("DELETE", "Removed item: " + name);
                loadData(); loadLogs();
            } catch (Exception e) { e.printStackTrace(); }
        }
    }

    private void generateLabel() {
        int row = table.getSelectedRow();
        if (row == -1) {
            JOptionPane.showMessageDialog(this, "Please select an item from the table first.", "No Item Selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Get the real data from the table model
        int modelRow = table.convertRowIndexToModel(row);
        int id = (int) tableModel.getValueAt(modelRow, 0);
        String name = (String) tableModel.getValueAt(modelRow, 1);
        String category = (String) tableModel.getValueAt(modelRow, 4);

        try {
            // 1. Create the string we want the scanner to read
            String barcodeData = "WMS-ID:" + id + " | " + name + " (" + category + ")";

            // 2. URL-encode it so it's safe to send over the internet (turns spaces into %20)
            String encodedData = URLEncoder.encode(barcodeData, "UTF-8");

            // 3. Call a free QR Code generation API
            String apiUrl = "https://api.qrserver.com/v1/create-qr-code/?size=200x200&data=" + encodedData;
            URL url = new URL(apiUrl);
            Image qrImage = ImageIO.read(url);

            // 4. Build a custom "Printable" Dialog to show the label
            JDialog labelDialog = new JDialog(this, "Print Label", true);
            labelDialog.setLayout(new BorderLayout(10, 10));
            labelDialog.getContentPane().setBackground(Color.WHITE);

            JLabel titleLabel = new JLabel("Warehouse Item Tracking Label", SwingConstants.CENTER);
            titleLabel.setFont(new Font("Monospaced", Font.BOLD, 16));

            JLabel imgLabel = new JLabel(new ImageIcon(qrImage));
            imgLabel.setHorizontalAlignment(SwingConstants.CENTER);

            JLabel itemInfo = new JLabel("<html><center><b>ID: " + id + "</b><br>" + name + "</center></html>", SwingConstants.CENTER);
            itemInfo.setFont(new Font("SansSerif", Font.PLAIN, 18));

            labelDialog.add(titleLabel, BorderLayout.NORTH);
            labelDialog.add(imgLabel, BorderLayout.CENTER);
            labelDialog.add(itemInfo, BorderLayout.SOUTH);

            labelDialog.setSize(350, 350);
            labelDialog.setLocationRelativeTo(this);
            labelDialog.setVisible(true);

        } catch (Exception ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Failed to generate QR Code. Check internet connection.", "Network Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void processBinaryFile() {
        JFileChooser chooser = new JFileChooser(new File("."));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try (DataInputStream dis = new DataInputStream(new FileInputStream(chooser.getSelectedFile()))) {
                byte[] magic = new byte[3]; dis.readFully(magic);
                if (new String(magic).equals("BRF")) {
                    dis.readInt(); int verts = dis.readInt();
                    nameField.setText(chooser.getSelectedFile().getName());
                    qtyField.setText(String.valueOf(verts));
                    priceField.setText("0.00"); catField.setText("Imported");
                }
            } catch (Exception e) { e.printStackTrace(); }
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            LoginDialog login = new LoginDialog(null);
            login.setVisible(true);
            if (login.isSucceeded()) {
                new InventoryApp(login.getUsername(), login.getRole()).setVisible(true);
            } else { System.exit(0); }
        });
    }
}

// --- PASTE THIS AT THE VERY BOTTOM OF YOUR FILE ---

class DashboardPanel extends JPanel {
    private Map<String, Integer> data = new HashMap<>();
    // A nice modern color palette
    private Color[] colors = {
            new Color(255, 99, 132), new Color(54, 162, 235),
            new Color(255, 206, 86), new Color(75, 192, 192),
            new Color(153, 102, 255), new Color(255, 159, 64)
    };

    public DashboardPanel() {
        setBackground(Color.WHITE);
    }

    public void updateData(Map<String, Integer> newData) {
        this.data = newData;
        repaint(); // Tells Java to redraw the panel!
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2d = (Graphics2D) g;

        // This makes the edges of the circle smooth instead of pixelated
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Title
        g2d.setFont(new Font("SansSerif", Font.BOLD, 24));
        g2d.setColor(Color.DARK_GRAY);
        g2d.drawString("Inventory Breakdown by Category", 50, 50);

        if (data == null || data.isEmpty()) {
            g2d.setFont(new Font("SansSerif", Font.PLAIN, 16));
            g2d.drawString("No inventory data to display.", 50, 100);
            return;
        }

        int total = data.values().stream().mapToInt(Integer::intValue).sum();
        if(total == 0) return; // Prevent divide by zero

        int startAngle = 0;
        int pieX = 50, pieY = 100, pieWidth = 400, pieHeight = 400;
        int legendX = 500, legendY = 120;
        int colorIndex = 0;
        int count = 0;

        g2d.setFont(new Font("SansSerif", Font.PLAIN, 14));

        for (Map.Entry<String, Integer> entry : data.entrySet()) {
            count++;
            int arcAngle;

            // To prevent a tiny gap at the end due to rounding decimals,
            // the last slice just fills whatever 360-degree space is left.
            if (count == data.size()) {
                arcAngle = 360 - startAngle;
            } else {
                arcAngle = (int) Math.round((entry.getValue() * 360.0) / total);
            }

            g2d.setColor(colors[colorIndex % colors.length]);

            // Draw the slice
            g2d.fillArc(pieX, pieY, pieWidth, pieHeight, startAngle, arcAngle);

            // Draw the Legend Box
            g2d.fillRect(legendX, legendY, 20, 20);
            g2d.setColor(Color.BLACK);

            // Draw the Legend Text (e.g., "Electronics (150 units - 35%)")
            int percentage = (int) Math.round((entry.getValue() * 100.0) / total);
            String legendText = String.format("%s (%d units - %d%%)", entry.getKey(), entry.getValue(), percentage);
            g2d.drawString(legendText, legendX + 35, legendY + 15);

            legendY += 40; // Move down for the next legend item
            startAngle += arcAngle;
            colorIndex++;
        }
    }
}

class LoginDialog extends JDialog {
    private JTextField usernameField;
    private JPasswordField passwordField;
    private boolean succeeded = false;
    private String username;
    private String role;

    // These variables match your main app to verify against your database
    private static final String URL = "jdbc:postgresql://localhost:5432/inventory_db";
    private static final String USER = "postgres";
    private static final String PASSWORD = "MS_Skyline";

    public LoginDialog(JFrame parent) {
        super(parent, "System Login", true);

        JPanel panel = new JPanel(new GridLayout(3, 2, 10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        panel.add(new JLabel("Username:"));
        usernameField = new JTextField(15);
        panel.add(usernameField);

        panel.add(new JLabel("Password:"));
        passwordField = new JPasswordField(15);
        panel.add(passwordField);

        JButton loginBtn = new JButton("Login");
        loginBtn.setBackground(new Color(0, 123, 255));
        loginBtn.setForeground(Color.WHITE);

        JButton cancelBtn = new JButton("Cancel");

        loginBtn.addActionListener(e -> authenticate());
        cancelBtn.addActionListener(e -> {
            succeeded = false;
            dispose();
        });

        panel.add(loginBtn);
        panel.add(cancelBtn);

        setContentPane(panel);
        pack();
        setResizable(false);
        setLocationRelativeTo(parent);
    }

    private void authenticate() {
        // Check credentials against the users table created in your initDatabase() method
        try (Connection conn = DriverManager.getConnection(URL, USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement("SELECT role FROM users WHERE username = ? AND password = ?")) {

            ps.setString(1, usernameField.getText());
            ps.setString(2, new String(passwordField.getPassword()));
            ResultSet rs = ps.executeQuery();

            if (rs.next()) {
                username = usernameField.getText();
                role = rs.getString("role");
                succeeded = true;
                dispose();
            } else {
                JOptionPane.showMessageDialog(this, "Invalid username or password.", "Login Error", JOptionPane.ERROR_MESSAGE);
                usernameField.setText("");
                passwordField.setText("");
                succeeded = false;
            }
        } catch (SQLException ex) {
            ex.printStackTrace();
            // If DB isn't initialized yet, allow fallback for the first run
            if (usernameField.getText().equals("admin") && new String(passwordField.getPassword()).equals("1234")) {
                username = "admin";
                role = "ADMIN";
                succeeded = true;
                dispose();
            } else {
                JOptionPane.showMessageDialog(this, "Database connection error.", "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // These methods resolve the missing method errors in your main method
    public boolean isSucceeded() { return succeeded; }
    public String getUsername() { return username; }
    public String getRole() { return role; }
}