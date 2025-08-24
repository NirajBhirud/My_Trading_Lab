import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.Timer;
import java.util.concurrent.ConcurrentHashMap;

    public class StockTradingPlatform extends JFrame {

            // ---------- pastel palette ----------
            static final Color P_BG = new Color(0xF5F7FB);
            static final Color P_PANEL = new Color(0xF0F4FF);
            static final Color P_CARD = new Color(0xFFF4F4);
            static final Color P_ACCENT = new Color(0x82B1FF);
            static final Color P_ACCENT_2 = new Color(0xFFB3BA);
            static final Color P_TEXT = new Color(0x2D3142);
            static final Color P_POS = new Color(0x8ED1C4);
            static final Color P_NEG = new Color(0xFFADAD);

            // ---------- models ----------
            static class Stock {
                final String ticker;
                final String name;
                double price;
                double open;
                double high;
                double low;
                long volume;

                Stock(String ticker, String name, double price) {
                    this.ticker = ticker;
                    this.name = name;
                    this.price = price;
                    this.open = price;
                    this.high = price;
                    this.low = price;
                    this.volume = 0;
                }

                double change() {
                    return price - open;
                }

                double changePct() {
                    return (price - open) / open * 100.0;
                }
            }

            static class Position {
                final String ticker;
                int qty;
                double avgPrice;

                Position(String ticker, int qty, double avgPrice) {
                    this.ticker = ticker;
                    this.qty = qty;
                    this.avgPrice = avgPrice;
                }
            }

            static class Trade {
                final LocalDateTime time;
                final String side; // BUY or SELL
                final String ticker;
                final int qty;
                final double price;

                Trade(LocalDateTime time, String side, String ticker, int qty, double price) {
                    this.time = time;
                    this.side = side;
                    this.ticker = ticker;
                    this.qty = qty;
                    this.price = price;
                }
            }

            static class Portfolio {
                double cash = 100_000.0;
                final Map<String, Position> positions = new LinkedHashMap<>();
                final java.util.List<Trade> trades = new ArrayList<>();
                final java.util.List<Double> equityHistory = new ArrayList<>();

                double marketValue(Map<String, Stock> mkt) {
                    double v = 0;
                    for (Position p : positions.values()) {
                        Stock s = mkt.get(p.ticker);
                        if (s != null) v += p.qty * s.price;
                    }
                    return v;
                }

                double totalEquity(Map<String, Stock> mkt) {
                    return cash + marketValue(mkt);
                }

                double unrealizedPL(Map<String, Stock> mkt) {
                    double pl = 0;
                    for (Position p : positions.values()) {
                        Stock s = mkt.get(p.ticker);
                        if (s != null) pl += (s.price - p.avgPrice) * p.qty;
                    }
                    return pl;
                }
            }

            static class MarketSimulator {
                private final Map<String, Stock> market = new ConcurrentHashMap<>();
                private final Random rng = new Random(42);
                private final Timer timer = new Timer("MarketTimer", true);
                private final java.util.List<Runnable> listeners = new ArrayList<>();

                Map<String, Stock> data() {
                    return market;
                }

                void addStock(Stock s) {
                    market.put(s.ticker, s);
                }

                void onTick(Runnable r) {
                    listeners.add(r);
                }

                void start() {
                    timer.scheduleAtFixedRate(new java.util.TimerTask() {
                        @Override
                        public void run() {
                            tick();
                        }
                    }, 500, 1000);
                }

                void stop() {
                    timer.cancel();
                }

                private void tick() {
                    for (Stock s : market.values()) {
                        // geometric brownian-esque random walk
                        double drift = 0.0005;
                        double vol = 0.02; // daily vol proxy
                        double eps = rng.nextGaussian() * vol / 60.0 + drift / 60.0;
                        double newPrice = Math.max(0.5, s.price * (1.0 + eps));
                        s.price = round2(newPrice);

                        // highs/lows & volume
                        s.high = Math.max(s.high, s.price);
                        s.low = Math.min(s.low, s.price);
                        s.volume += 100 + rng.nextInt(1000);
                    }
                    listeners.forEach(Runnable::run);
                }
            }

            // ---------- persistence ----------
            static class Store {
                final Path root = Path.of(System.getProperty("user.home"), ".papertrader");
                final Path positionsCsv = root.resolve("positions.csv");
                final Path tradesCsv = root.resolve("trades.csv");
                final Path cashTxt = root.resolve("cash.txt");

                void save(Portfolio pf) {
                    try {
                        if (!Files.exists(root)) Files.createDirectories(root);
                        // positions
                        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(positionsCsv))) {
                            pw.println("ticker,qty,avgPrice");
                            for (Position p : pf.positions.values())
                                pw.println(p.ticker + "," + p.qty + "," + p.avgPrice);
                        }
                        // trades
                        DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
                        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(tradesCsv))) {
                            pw.println("time,side,ticker,qty,price");
                            for (Trade t : pf.trades)
                                pw.println(fmt.format(t.time) + "," + t.side + "," + t.ticker + "," + t.qty + "," + t.price);
                        }
                        // cash
                        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(cashTxt))) {
                            pw.println(pf.cash);
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }

                void load(Portfolio pf) {
                    try {
                        if (Files.exists(cashTxt)) {
                            pf.cash = Double.parseDouble(Files.readString(cashTxt).trim());
                        }
                        if (Files.exists(positionsCsv)) {
                            java.util.List<String> lines = Files.readAllLines(positionsCsv);
                            for (int i = 1; i < lines.size(); i++) {
                                String[] a = lines.get(i).split(",");
                                if (a.length >= 3) {
                                    pf.positions.put(a[0], new Position(a[0], Integer.parseInt(a[1]), Double.parseDouble(a[2])));
                                }
                            }
                        }
                        if (Files.exists(tradesCsv)) {
                            DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
                            java.util.List<String> lines = Files.readAllLines(tradesCsv);
                            for (int i = 1; i < lines.size(); i++) {
                                String[] a = lines.get(i).split(",");
                                if (a.length >= 5)
                                    pf.trades.add(new Trade(LocalDateTime.parse(a[0], fmt), a[1], a[2],
                                            Integer.parseInt(a[3]), Double.parseDouble(a[4])));
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            // ---------- table models ----------
            static class MarketTableModel extends AbstractTableModel {
                final String[] cols = {"Ticker", "Name", "Price", "Change", "Change %", "High", "Low", "Volume"};
                final java.util.List<Stock> rows = new ArrayList<>();

                void setRows(Collection<Stock> s) {
                    rows.clear();
                    rows.addAll(s);
                    fireTableDataChanged();
                }

                @Override
                public int getRowCount() {
                    return rows.size();
                }

                @Override
                public int getColumnCount() {
                    return cols.length;
                }

                @Override
                public String getColumnName(int column) {
                    return cols[column];
                }

                @Override
                public Object getValueAt(int r, int c) {
                    Stock s = rows.get(r);
                    return switch (c) {
                        case 0 -> s.ticker;
                        case 1 -> s.name;
                        case 2 -> s.price;
                        case 3 -> s.change();
                        case 4 -> s.changePct();
                        case 5 -> s.high;
                        case 6 -> s.low;
                        case 7 -> s.volume;
                        default -> "";
                    };
                }

                @Override
                public Class<?> getColumnClass(int c) {
                    return switch (c) {
                        case 2, 3, 4, 5, 6 -> Double.class;
                        case 7 -> Long.class;
                        default -> String.class;
                    };
                }
            }

            static class PositionTableModel extends AbstractTableModel {
                final String[] cols = {"Ticker", "Qty", "Avg Price", "Last", "P/L", "P/L %", "Value"};
                final java.util.List<Object[]> rows = new ArrayList<>();

                @Override
                public int getRowCount() {
                    return rows.size();
                }

                @Override
                public int getColumnCount() {
                    return cols.length;
                }

                @Override
                public String getColumnName(int column) {
                    return cols[column];
                }

                @Override
                public Object getValueAt(int r, int c) {
                    return rows.get(r)[c];
                }

                void rebuild(Portfolio pf, Map<String, Stock> mkt) {
                    rows.clear();
                    for (Position p : pf.positions.values()) {
                        Stock s = mkt.get(p.ticker);
                        double last = s != null ? s.price : p.avgPrice;
                        double pl = (last - p.avgPrice) * p.qty;
                        double plPct = (last - p.avgPrice) / p.avgPrice * 100.0;
                        double value = p.qty * last;
                        rows.add(new Object[]{p.ticker, p.qty, round2(p.avgPrice), round2(last), round2(pl), round2(plPct), round2(value)});
                    }
                    fireTableDataChanged();
                }
            }

            static class TradeTableModel extends AbstractTableModel {
                final String[] cols = {"Time", "Side", "Ticker", "Qty", "Price"};
                final java.util.List<Trade> rows = new ArrayList<>();

                @Override
                public int getRowCount() {
                    return rows.size();
                }

                @Override
                public int getColumnCount() {
                    return cols.length;
                }

                @Override
                public String getColumnName(int column) {
                    return cols[column];
                }

                @Override
                public Object getValueAt(int r, int c) {
                    Trade t = rows.get(r);
                    return switch (c) {
                        case 0 -> t.time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                        case 1 -> t.side;
                        case 2 -> t.ticker;
                        case 3 -> t.qty;
                        case 4 -> t.price;
                        default -> "";
                    };
                }

                void setRows(java.util.List<Trade> ts) {
                    rows.clear();
                    rows.addAll(ts);
                    fireTableDataChanged();
                }

                @Override
                public Class<?> getColumnClass(int c) {
                    return c == 3 ? Integer.class : (c == 4 ? Double.class : String.class);
                }
            }

            // ---------- UI helpers ----------
            static JButton btn (String text){
                JButton b = new JButton(text);
                b.setBackground(new Color(0xE8EDFF));
                b.setForeground(P_TEXT);
                b.setFocusPainted(false);
                b.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
                b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                return b;
            }
            static JLabel title (String t){
                JLabel l = new JLabel(t);
                l.setFont(l.getFont().deriveFont(Font.BOLD, 20f));
                l.setForeground(P_TEXT);
                return l;
            }
            static JPanel card (Component...kids){
                JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 10));
                p.setBackground(P_PANEL);
                p.setBorder(new EmptyBorder(10, 12, 10, 12));
                for (Component c : kids) p.add(c);
                return p;
            }
            static String fmt ( double v){
                return new DecimalFormat("#,##0.00").format(v);
            }
            static double round2 ( double v){
                return Math.round(v * 100.0) / 100.0;
            }

            // ---------- chart panel ----------
            static class LineChartPanel extends JPanel {
                java.util.List<Double> series = new ArrayList<>();
                String title = "";

                LineChartPanel() {
                    setBackground(Color.WHITE);
                    setPreferredSize(new Dimension(600, 250));
                }

                void setData(java.util.List<Double> s) {
                    this.series = new ArrayList<>(s);
                    repaint();
                }

                void setTitle(String t) {
                    title = t;
                }

                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    Graphics2D g2 = (Graphics2D) g;
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight();
                    g2.setColor(PANEL_BG());
                    g2.fillRoundRect(10, 10, w - 20, h - 20, 20, 20);
                    g2.setColor(P_TEXT);
                    g2.setFont(getFont().deriveFont(Font.BOLD, 14f));
                    g2.drawString(title, 22, 30);

                    if (series.isEmpty()) return;
                    double min = Collections.min(series), max = Collections.max(series);
                    if (max == min) {
                        max += 1;
                        min -= 1;
                    }
                    int left = 30, right = 20, top = 40, bottom = 30;
                    int gw = w - left - right, gh = h - top - bottom;
                    // axes
                    g2.setColor(new Color(0, 0, 0, 40));
                    g2.drawLine(left, h - bottom, w - right, h - bottom);
                    g2.drawLine(left, top, left, h - bottom);

                    Path2D path = new Path2D.Double();
                    for (int i = 0; i < series.size(); i++) {
                        double x = left + (gw * 1.0 * i / Math.max(1, series.size() - 1));
                        double y = top + gh - (series.get(i) - min) / (max - min) * gh;
                        if (i == 0) path.moveTo(x, y);
                        else path.lineTo(x, y);
                    }
                    g2.setStroke(new BasicStroke(2f));
                    g2.setColor(P_ACCENT);
                    g2.draw(path);
                }

                private Color PANEL_BG() {
                    return new Color(0xF7F9FF);
                }
            }

            // ---------- app state ----------
            private final MarketSimulator market = new MarketSimulator();
            private final Portfolio portfolio = new Portfolio();
            private final Store store = new Store();

            // UI
            private final MarketTableModel marketModel = new MarketTableModel();
            private final PositionTableModel posModel = new PositionTableModel();
            private final TradeTableModel tradeModel = new TradeTableModel();
            private final JTable marketTable = new JTable(marketModel);
            private final JTable posTable = new JTable(posModel);
            private final JTable tradeTable = new JTable(tradeModel);
            private final JLabel cashLbl = new JLabel();
            private final JLabel mvLbl = new JLabel();
            private final JLabel eqLbl = new JLabel();
            private final JLabel plLbl = new JLabel();
            private final JTextField searchField = new JTextField(16);
            private final JTextField tickerField = new JTextField(6);
            private final JSpinner qtySpinner = new JSpinner(new SpinnerNumberModel(10, 1, 1_000_000, 1));
            private final LineChartPanel equityChart = new LineChartPanel();

        public StockTradingPlatform() {
                super("MyTradingLab");
                setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                setMinimumSize(new Dimension(1100, 720));
                setLocationRelativeTo(null);
                installPastelLAF();

                // demo universe
                market.addStock(new Stock("AAPL", "Apple Inc.", 190.20));
                market.addStock(new Stock("MSFT", "Microsoft", 430.10));
                market.addStock(new Stock("GOOG", "Alphabet Class C", 172.35));
                market.addStock(new Stock("AMZN", "Amazon.com", 176.82));
                market.addStock(new Stock("TSLA", "Tesla", 215.90));
                market.addStock(new Stock("NVDA", "NVIDIA", 118.20));
                market.addStock(new Stock("META", "Meta Platforms", 485.55));
                market.addStock(new Stock("NFLX", "Netflix", 630.40));

                // load persisted portfolio
                store.load(portfolio);

                // layout
                setLayout(new BorderLayout());
                add(buildTopBar(), BorderLayout.NORTH);
                add(buildTabs(), BorderLayout.CENTER);

                // market updates
                market.onTick(() -> {
                    SwingUtilities.invokeLater(() -> {
                        marketModel.setRows(market.data().values());
                        refreshPortfolioViews();
                        captureEquity();
                    });
                });
                marketModel.setRows(market.data().values());
                refreshPortfolioViews();
                captureEquity();

                // start
                market.start();

                // save on exit
                addWindowListener(new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        store.save(portfolio);
                        market.stop();
                    }
                });
            }

            private JComponent buildTopBar () {
                JPanel p = new JPanel(new BorderLayout());
                p.setBackground(P_BG);
                p.setBorder(new EmptyBorder(14, 18, 10, 18));
                var left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
                left.setOpaque(false);
                JLabel t = title("📈 MyTradingLab");
                left.add(t);
                left.add(new JLabel("— UI Demo"));
                var right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
                right.setOpaque(false);

                cashLbl.setFont(cashLbl.getFont().deriveFont(Font.BOLD));
                mvLbl.setFont(mvLbl.getFont().deriveFont(Font.BOLD));
                eqLbl.setFont(eqLbl.getFont().deriveFont(Font.BOLD));
                plLbl.setFont(plLbl.getFont().deriveFont(Font.BOLD));

                right.add(card(new JLabel("Cash:"), cashLbl));
                right.add(card(new JLabel("Market Value:"), mvLbl));
                right.add(card(new JLabel("Equity:"), eqLbl));
                right.add(card(new JLabel("Unrealized P/L:"), plLbl));
                p.add(left, BorderLayout.WEST);
                p.add(right, BorderLayout.EAST);
                return p;
            }

            private JTabbedPane buildTabs () {
                JTabbedPane tabs = new JTabbedPane();
                tabs.addTab("Market", buildMarketTab());
                tabs.addTab("Portfolio", buildPortfolioTab());
                tabs.addTab("Trades", buildTradesTab());
                return tabs;
            }

            private JComponent buildMarketTab () {
                JPanel root = new JPanel(new BorderLayout(10, 10));
                root.setBorder(new EmptyBorder(12, 12, 12, 12));
                root.setBackground(P_BG);

                // top controls
                JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
                top.setOpaque(false);
                top.add(new JLabel("Search:"));
                top.add(searchField);

                TableRowSorter<MarketTableModel> sorter = new TableRowSorter<>(marketModel);
                marketTable.setRowSorter(sorter);
                searchField.getDocument().addDocumentListener((SimpleDocumentListener) e -> {
                    String s = searchField.getText().trim().toLowerCase();
                    if (s.isEmpty()) sorter.setRowFilter(null);
                    else sorter.setRowFilter(RowFilter.regexFilter("(?i)" + s));
                });

                // buy/sell controls
                JPanel tradeBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
                tradeBox.setOpaque(false);
                tickerField.setText("AAPL");
                tradeBox.add(new JLabel("Ticker:"));
                tradeBox.add(tickerField);
                tradeBox.add(new JLabel("Qty:"));
                tradeBox.add(qtySpinner);
                JButton buyBtn = btn("Buy");
                JButton sellBtn = btn("Sell");
                stylePrimary(buyBtn);
                styleDanger(sellBtn);
                buyBtn.addActionListener(e -> doTrade("BUY"));
                sellBtn.addActionListener(e -> doTrade("SELL"));
                tradeBox.add(buyBtn);
                tradeBox.add(sellBtn);

                top.add(Box.createHorizontalStrut(20));
                top.add(new JSeparator(SwingConstants.VERTICAL));
                top.add(Box.createHorizontalStrut(20));
                top.add(tradeBox);
                root.add(top, BorderLayout.NORTH);

                // market table
                marketTable.setFillsViewportHeight(true);
                marketTable.setRowHeight(28);
                formatMarketTable();
                root.add(new JScrollPane(marketTable), BorderLayout.CENTER);

                // equity chart
                equityChart.setTitle("Portfolio Equity");
                equityChart.setBackground(P_BG);
                root.add(equityChart, BorderLayout.SOUTH);

                return root;
            }

            private JComponent buildPortfolioTab () {
                JPanel root = new JPanel(new BorderLayout(10, 10));
                root.setBorder(new EmptyBorder(12, 12, 12, 12));
                root.setBackground(P_BG);

                posTable.setFillsViewportHeight(true);
                posTable.setRowHeight(28);
                colorizePLCells(posTable, 4, 5);
                root.add(new JScrollPane(posTable), BorderLayout.CENTER);

                return root;
            }

            private JComponent buildTradesTab () {
                JPanel root = new JPanel(new BorderLayout(10, 10));
                root.setBorder(new EmptyBorder(12, 12, 12, 12));
                root.setBackground(P_BG);

                tradeTable.setFillsViewportHeight(true);
                tradeTable.setRowHeight(28);
                root.add(new JScrollPane(tradeTable), BorderLayout.CENTER);

                return root;
            }

            // ---------- actions ----------
            private void doTrade (String side){
                String tk = tickerField.getText().trim().toUpperCase();
                if (!market.data().containsKey(tk)) {
                    JOptionPane.showMessageDialog(this, "Unknown ticker: " + tk);
                    return;
                }
                int qty = (Integer) qtySpinner.getValue();
                if (qty <= 0) {
                    JOptionPane.showMessageDialog(this, "Quantity must be positive.");
                    return;
                }

                Stock s = market.data().get(tk);
                double price = s.price;
                if ("BUY".equals(side)) {
                    double cost = qty * price;
                    if (cost > portfolio.cash) {
                        JOptionPane.showMessageDialog(this, "Insufficient cash.");
                        return;
                    }
                    portfolio.cash -= cost;
                    Position p = portfolio.positions.getOrDefault(tk, new Position(tk, 0, 0));
                    // new average price
                    p.avgPrice = (p.avgPrice * p.qty + cost) / (p.qty + qty);
                    p.qty += qty;
                    portfolio.positions.put(tk, p);
                    portfolio.trades.add(new Trade(LocalDateTime.now(), "BUY", tk, qty, price));
                } else { // SELL
                    Position p = portfolio.positions.get(tk);
                    if (p == null || p.qty < qty) {
                        JOptionPane.showMessageDialog(this, "Not enough shares to sell.");
                        return;
                    }
                    portfolio.cash += qty * price;
                    p.qty -= qty;
                    if (p.qty == 0) portfolio.positions.remove(tk);
                    portfolio.trades.add(new Trade(LocalDateTime.now(), "SELL", tk, qty, price));
                }
                refreshPortfolioViews();
                tradeModel.setRows(portfolio.trades);
                captureEquity();
            }

            private void refreshPortfolioViews () {
                posModel.rebuild(portfolio, market.data());
                cashLbl.setText("₹ " + fmt(portfolio.cash));
                mvLbl.setText("₹ " + fmt(portfolio.marketValue(market.data())));
                eqLbl.setText("₹ " + fmt(portfolio.totalEquity(market.data())));
                double pl = portfolio.unrealizedPL(market.data());
                plLbl.setText((pl >= 0 ? "+" : "") + "₹ " + fmt(pl));
                plLbl.setForeground(pl >= 0 ? new Color(0x1B8B6A) : new Color(0xB23A48));
            }

            private void captureEquity () {
                double eq = portfolio.totalEquity(market.data());
                portfolio.equityHistory.add(eq);
                if (portfolio.equityHistory.size() > 240) // ~4 minutes of points
                    portfolio.equityHistory.remove(0);
                equityChart.setData(portfolio.equityHistory);
            }

            // ---------- styling ----------
            private void installPastelLAF () {
                UIManager.put("Table.alternateRowColor", new Color(0xF7FAFF));
                UIManager.put("Table.background", Color.WHITE);
                UIManager.put("Table.gridColor", new Color(0xEAEFF8));
                UIManager.put("Table.selectionBackground", new Color(0xD6E4FF));
                UIManager.put("Panel.background", P_BG);
                UIManager.put("Label.foreground", P_TEXT);
                UIManager.put("TabbedPane.selected", P_PANEL);
                UIManager.put("TabbedPane.contentAreaColor", P_PANEL);
            }

            private void stylePrimary (JButton b){
                b.setBackground(new Color(0xDDE8FF));
                b.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(new Color(0xBBD0FF)),
                        new EmptyBorder(8, 16, 8, 16)
                ));
            }
            private void styleDanger (JButton b){
                b.setBackground(new Color(0xFFE7EA));
                b.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(new Color(0xFFCAD0)),
                        new EmptyBorder(8, 16, 8, 16)
                ));
            }

            private void formatMarketTable () {
                marketTable.setDefaultRenderer(Double.class, new DefaultTableCellRenderer() {
                    final DecimalFormat df2 = new DecimalFormat("#,##0.00");

                    @Override
                    protected void setValue(Object value) {
                        setText(df2.format(value));
                    }
                });
                marketTable.setDefaultRenderer(Long.class, new DefaultTableCellRenderer() {
                    final DecimalFormat d = new DecimalFormat("#,##0");

                    @Override
                    protected void setValue(Object v) {
                        setText(d.format(v));
                    }
                });
                // change columns coloring
                DefaultTableCellRenderer ch = new DefaultTableCellRenderer() {
                    final DecimalFormat df = new DecimalFormat("#,##0.00");

                    @Override
                    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                        Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                        double v = ((Number) value).doubleValue();
                        c.setForeground(v >= 0 ? new Color(0x1B8B6A) : new Color(0xB23A48));
                        setText((v >= 0 ? "+" : "") + df.format(v));
                        if (isSelected) c.setForeground(P_TEXT);
                        return c;
                    }
                };
                marketTable.getColumnModel().getColumn(3).setCellRenderer(ch);
                marketTable.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
                    final DecimalFormat df = new DecimalFormat("#0.00'%'");

                    @Override
                    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                        Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                        double v = ((Number) value).doubleValue();
                        c.setForeground(v >= 0 ? new Color(0x1B8B6A) : new Color(0xB23A48));
                        setText((v >= 0 ? "+" : "") + df.format(v));
                        if (isSelected) c.setForeground(P_TEXT);
                        return c;
                    }
                });
            }

            private void colorizePLCells (JTable t,int...cols){
                DefaultTableCellRenderer r = new DefaultTableCellRenderer() {
                    final DecimalFormat df = new DecimalFormat("#,##0.00");

                    @Override
                    public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                        Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                        double v = ((Number) value).doubleValue();
                        c.setForeground(v >= 0 ? new Color(0x1B8B6A) : new Color(0xB23A48));
                        setText((v >= 0 ? "+" : "") + df.format(v));
                        if (column == 5) setText((v >= 0 ? "+" : "") + new DecimalFormat("#0.00'%'").format(v));
                        if (isSelected) c.setForeground(P_TEXT);
                        return c;
                    }
                };
                for (int c : cols) t.getColumnModel().getColumn(c).setCellRenderer(r);
            }

            // ---------- util ----------
            // tiny document-listener adapter
            interface SimpleDocumentListener extends javax.swing.event.DocumentListener {
                void update(javax.swing.event.DocumentEvent e);

                @Override
                default void insertUpdate(javax.swing.event.DocumentEvent e) {
                    update(e);
                }

                @Override
                default void removeUpdate(javax.swing.event.DocumentEvent e) {
                    update(e);
                }

                @Override
                default void changedUpdate(javax.swing.event.DocumentEvent e) {
                    update(e);
                }
            }

            // ---------- main ----------
            public static void main (String[]args){
                SwingUtilities.invokeLater(() -> new StockTradingPlatform().setVisible(true));
            }
        }


