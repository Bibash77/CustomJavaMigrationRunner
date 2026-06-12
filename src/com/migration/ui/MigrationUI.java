package com.migration.ui;

import com.migration.AppContext;
import com.migration.exception.MigrationException;
import com.migration.maintenance.TruncateService;
import com.migration.registry.ServiceConstants;
import com.migration.registry.ServiceFactory;
import com.migration.runner.MigrationRunner;
import com.migration.service.AbstractService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class MigrationUI {

    private static final Logger log = LoggerFactory.getLogger(MigrationUI.class);

    private static final Color COLOR_RUN_STEP   = new Color(0x8A, 0x8A, 0x8A);
    private static final Color COLOR_CLEAN      = new Color(0xD9, 0x2D, 0x20);
    private static final Color COLOR_RUN_ALL    = new Color(0x27, 0xAE, 0x60);
    private static final Color COLOR_NEUTRAL    = new Color(0xCC, 0xCC, 0xCC);
    private static final Color COLOR_WHITE      = Color.WHITE;

    private static final int WINDOW_WIDTH      = 560;
    private static final int WINDOW_HEIGHT     = 520;
    private static final int RUN_BUTTON_WIDTH  = 140;
    private static final int SMALL_BUTTON_WIDTH = 100;

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final AppContext ctx;
    private JFrame frame;

    private JCheckBox cbSampleMaster;
    private JCheckBox cbSampleTransaction;

    private JButton btnStep1;
    private JButton btnStep2;
    private JButton btnStep3;
    private JButton btnRunAll;
    private JButton btnCleanData;

    private JLabel statusBar;

    private volatile boolean running = false;

    public MigrationUI(AppContext ctx) {
        this.ctx = ctx;
    }

    public void show() {
        frame = new JFrame("Migration Tool");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(WINDOW_WIDTH, WINDOW_HEIGHT);
        frame.setLocationRelativeTo(null);
        frame.setResizable(false);

        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(new EmptyBorder(15, 15, 15, 15));

        root.add(buildStep1Panel());
        root.add(Box.createVerticalStrut(15));
        root.add(buildStep2Panel());
        root.add(Box.createVerticalStrut(15));
        root.add(buildStep3Panel());
        root.add(Box.createVerticalStrut(15));
        root.add(buildBottomPanel());

        frame.setContentPane(root);
        frame.add(buildStatusBar(), BorderLayout.SOUTH);
        frame.setVisible(true);
    }

    private JPanel buildStatusBar() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, COLOR_NEUTRAL),
                new EmptyBorder(4, 10, 4, 10)));
        statusBar = new JLabel("Ready");
        panel.add(statusBar, BorderLayout.WEST);
        return panel;
    }

    private JPanel buildStep1Panel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(new CompoundBorder(new TitledBorder("STEP 1 — Master Data"), new EmptyBorder(14, 14, 14, 14)));

        cbSampleMaster = new JCheckBox(ServiceConstants.SAMPLE_MASTER_SERVICE, true);
        panel.add(cbSampleMaster, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        JButton selectAll = new JButton("Select All");
        JButton clearAll  = new JButton("Clear All");
        btnStep1 = new JButton("▶ Run Step 1");

        styleSmallButton(selectAll);
        styleSmallButton(clearAll);
        styleRunStepButton(btnStep1);

        selectAll.addActionListener(e -> cbSampleMaster.setSelected(true));
        clearAll.addActionListener(e -> cbSampleMaster.setSelected(false));
        btnStep1.addActionListener(e -> onRunStep1());

        buttons.add(selectAll);
        buttons.add(clearAll);
        buttons.add(btnStep1);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildStep2Panel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(new CompoundBorder(new TitledBorder("STEP 2 — Transaction Data"), new EmptyBorder(14, 14, 14, 14)));

        cbSampleTransaction = new JCheckBox(ServiceConstants.SAMPLE_TRANSACTION_SERVICE, true);
        panel.add(cbSampleTransaction, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        JButton selectAll = new JButton("Select All");
        JButton clearAll  = new JButton("Clear All");
        btnStep2 = new JButton("▶ Run Step 2");

        styleSmallButton(selectAll);
        styleSmallButton(clearAll);
        styleRunStepButton(btnStep2);

        selectAll.addActionListener(e -> cbSampleTransaction.setSelected(true));
        clearAll.addActionListener(e -> cbSampleTransaction.setSelected(false));
        btnStep2.addActionListener(e -> onRunStep2());

        buttons.add(selectAll);
        buttons.add(clearAll);
        buttons.add(btnStep2);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildStep3Panel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(new CompoundBorder(new TitledBorder("STEP 3 — Post Processing"), new EmptyBorder(14, 14, 14, 14)));

        btnStep3 = new JButton("▶ Run Step 3");
        styleRunStepButton(btnStep3);
        btnStep3.addActionListener(e -> onRunStep3());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        buttons.add(btnStep3);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildBottomPanel() {
        JPanel outer = new JPanel(new BorderLayout());
        outer.setBorder(new EmptyBorder(10, 0, 0, 0));

        JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
        outer.add(separator, BorderLayout.NORTH);

        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new EmptyBorder(14, 14, 14, 14));

        btnCleanData = new JButton("Clean Data");
        btnRunAll    = new JButton("▶ Run All");

        styleColoredButton(btnCleanData, COLOR_CLEAN);
        styleColoredButton(btnRunAll, COLOR_RUN_ALL);

        btnCleanData.addActionListener(e -> onCleanData());
        btnRunAll.addActionListener(e -> onRunAll());

        panel.add(btnCleanData, BorderLayout.WEST);
        panel.add(btnRunAll, BorderLayout.EAST);

        outer.add(panel, BorderLayout.CENTER);
        return outer;
    }

    private void styleRunStepButton(JButton button) {
        button.setBackground(COLOR_RUN_STEP);
        button.setForeground(COLOR_WHITE);
        button.setOpaque(true);
        button.setBorderPainted(false);
        button.setPreferredSize(new Dimension(RUN_BUTTON_WIDTH, button.getPreferredSize().height));
    }

    private void styleColoredButton(JButton button, Color color) {
        button.setBackground(color);
        button.setForeground(COLOR_WHITE);
        button.setOpaque(true);
        button.setBorderPainted(false);
        button.setPreferredSize(new Dimension(RUN_BUTTON_WIDTH, button.getPreferredSize().height));
    }

    private void styleSmallButton(JButton button) {
        button.setBackground(COLOR_NEUTRAL);
        button.setOpaque(true);
        button.setBorderPainted(false);
        button.setPreferredSize(new Dimension(SMALL_BUTTON_WIDTH, button.getPreferredSize().height));
    }

    private void onRunStep1() {
        List<AbstractService> services = new ArrayList<>();
        if (cbSampleMaster.isSelected()) {
            services.add(ServiceFactory.create(ServiceConstants.SAMPLE_MASTER_SERVICE, ctx));
        }
        if (services.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No services selected for Step 1.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(frame,
                "Run Step 1 with " + services.size() + " service(s)?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;
        runInBackground(btnStep1, () -> MigrationRunner.runStep1(services), "Step 1");
    }

    private void onRunStep2() {
        List<AbstractService> services = new ArrayList<>();
        if (cbSampleTransaction.isSelected()) {
            services.add(ServiceFactory.create(ServiceConstants.SAMPLE_TRANSACTION_SERVICE, ctx));
        }
        if (services.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No services selected for Step 2.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(frame,
                "Run Step 2 with " + services.size() + " service(s)?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;
        runInBackground(btnStep2, () -> MigrationRunner.runStep2(services), "Step 2");
    }

    private void onRunStep3() {
        int confirm = JOptionPane.showConfirmDialog(frame,
                "Run Step 3 post-processing?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;
        runInBackground(btnStep3, this::executePostProcessing, "Step 3 post-processing");
    }

    private void executePostProcessing() {
        log.info("=== Step 3 POST PROCESSING START ===");
        // Direct DB update — no service pipeline
        // Add post-processing statements here as needed
        try (java.sql.Connection conn = ctx.target.getConnection()) {
            conn.setAutoCommit(true);
            try (java.sql.Statement stmt = conn.createStatement()) {
                // placeholder: update a status flag on migrated rows
                stmt.execute(
                    "UPDATE target_sample_master SET code = code WHERE 1 = 0"
                );
            }
        } catch (java.sql.SQLException e) {
            throw new MigrationException("Step 3 post-processing failed: " + e.getMessage(), e);
        }
        log.info("=== Step 3 POST PROCESSING DONE ===");
    }

    private void onRunAll() {
        List<AbstractService> step1 = new ArrayList<>();
        List<AbstractService> step2 = new ArrayList<>();
        if (cbSampleMaster.isSelected()) {
            step1.add(ServiceFactory.create(ServiceConstants.SAMPLE_MASTER_SERVICE, ctx));
        }
        if (cbSampleTransaction.isSelected()) {
            step2.add(ServiceFactory.create(ServiceConstants.SAMPLE_TRANSACTION_SERVICE, ctx));
        }
        if (step1.isEmpty() && step2.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No services selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        StringBuilder msg = new StringBuilder("Run All with:\n");
        step1.forEach(s -> msg.append("  [Step1] ").append(s.getClass().getSimpleName()).append("\n"));
        step2.forEach(s -> msg.append("  [Step2] ").append(s.getClass().getSimpleName()).append("\n"));
        int confirm = JOptionPane.showConfirmDialog(frame, msg.toString(), "Confirm Run All", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;
        List<AbstractService> finalStep1 = step1;
        List<AbstractService> finalStep2 = step2;
        runInBackground(btnRunAll, () -> MigrationRunner.runAll(finalStep1, finalStep2), "Run All");
    }

    private void onCleanData() {
        int confirm = JOptionPane.showConfirmDialog(frame,
                "Clean ALL migration data? This will truncate target tables.", "Confirm Clean",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;
        runInBackground(btnCleanData, () -> new TruncateService(ctx).truncate("ALL"), "Clean Data");
    }

    private void runInBackground(JButton triggerButton, Runnable task, String label) {
        setAllRunButtonsEnabled(false);
        SwingUtilities.invokeLater(() -> {
            triggerButton.setText("⟳ Running...");
            triggerButton.setEnabled(false);
        });
        new Thread(() -> {
            try {
                task.run();
                SwingUtilities.invokeLater(() -> {
                    triggerButton.setText("✔ Done");
                    triggerButton.setEnabled(true);
                    setAllRunButtonsEnabled(true);
                    statusBar.setText("✔ " + label + " completed — " + LocalTime.now().format(TIME_FORMAT));
                    Timer timer = new Timer(3000, e -> triggerButton.setText(defaultLabel(triggerButton)));
                    timer.setRepeats(false);
                    timer.start();
                });
            } catch (Exception e) {
                log.error("Task failed: {}", e.getMessage(), e);
                SwingUtilities.invokeLater(() -> {
                    triggerButton.setText(defaultLabel(triggerButton));
                    triggerButton.setEnabled(true);
                    setAllRunButtonsEnabled(true);
                    JOptionPane.showMessageDialog(frame,
                            "Error: " + e.getMessage(), "Migration Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }).start();
    }

    private void setAllRunButtonsEnabled(boolean enabled) {
        SwingUtilities.invokeLater(() -> {
            btnStep1.setEnabled(enabled);
            btnStep2.setEnabled(enabled);
            btnStep3.setEnabled(enabled);
            btnRunAll.setEnabled(enabled);
            btnCleanData.setEnabled(enabled);
            cbSampleMaster.setEnabled(enabled);
            cbSampleTransaction.setEnabled(enabled);
        });
    }

    private String defaultLabel(JButton button) {
        if (button == btnStep1)    return "▶ Run Step 1";
        if (button == btnStep2)    return "▶ Run Step 2";
        if (button == btnStep3)    return "▶ Run Step 3";
        if (button == btnRunAll)   return "▶ Run All";
        if (button == btnCleanData) return "Clean Data";
        return button.getText();
    }
}