package com.dbtool.ui.components;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * Reusable text input field that optionally reveals an inline calendar picker button
 * when bound to a DATE / TIMESTAMP column.
 */
public class DatePickerField extends JPanel {
    private final JTextField textField = new JTextField();
    private final JButton calendarButton = new JButton();
    private boolean dateMode = false;
    private String basePlaceholder = "Enter value...";

    public DatePickerField() {
        super(new BorderLayout(2, 0));
        setOpaque(false);

        textField.putClientProperty("JTextField.placeholderText", basePlaceholder);

        calendarButton.setIcon(createCalendarIcon(14, 14));
        calendarButton.setToolTipText("Pick date from calendar");
        calendarButton.setFocusable(false);
        calendarButton.setMargin(new Insets(1, 5, 1, 5));
        calendarButton.setPreferredSize(new Dimension(26, 26));
        calendarButton.setVisible(false);
        calendarButton.addActionListener(e -> showCalendarPopup());

        add(textField, BorderLayout.CENTER);
        add(calendarButton, BorderLayout.EAST);
    }

    public JTextField getTextField() {
        return textField;
    }

    public String getText() {
        return textField.getText();
    }

    public void setText(String text) {
        textField.setText(text);
    }

    public void setPlaceholder(String placeholder) {
        this.basePlaceholder = placeholder != null ? placeholder : "";
        updatePlaceholder();
    }

    public void setDateMode(boolean dateMode) {
        if (this.dateMode == dateMode) return;
        this.dateMode = dateMode;
        calendarButton.setVisible(dateMode);
        updatePlaceholder();
        revalidate();
        repaint();
    }

    public boolean isDateMode() {
        return dateMode;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        textField.setEnabled(enabled);
        calendarButton.setEnabled(enabled);
    }

    @Override
    public void setToolTipText(String text) {
        super.setToolTipText(text);
        textField.setToolTipText(text);
    }

    private void updatePlaceholder() {
        if (dateMode) {
            if (basePlaceholder.toLowerCase(Locale.ROOT).contains("from")) {
                textField.putClientProperty("JTextField.placeholderText", "From (YYYY-MM-DD)");
            } else if (basePlaceholder.toLowerCase(Locale.ROOT).contains("to")) {
                textField.putClientProperty("JTextField.placeholderText", "To (YYYY-MM-DD)");
            } else {
                textField.putClientProperty("JTextField.placeholderText", "YYYY-MM-DD");
            }
        } else {
            textField.putClientProperty("JTextField.placeholderText", basePlaceholder);
        }
    }

    public void showCalendarPopup() {
        if (!isEnabled()) return;
        LocalDate initialDate = parseDatePrefix(textField.getText());
        LocalDate today = LocalDate.now();
        final YearMonth[] shownMonth = {
            initialDate != null ? YearMonth.from(initialDate) : YearMonth.from(today)
        };

        JPopupMenu popup = new JPopupMenu();
        popup.setLayout(new BorderLayout(4, 4));
        popup.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIManager.getColor("Component.borderColor") != null
                ? UIManager.getColor("Component.borderColor") : new Color(90, 96, 110), 1),
            new EmptyBorder(6, 6, 6, 6)
        ));

        JPanel header = new JPanel(new BorderLayout(2, 0));
        header.setOpaque(false);
        JPanel leftNav = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        leftNav.setOpaque(false);
        JPanel rightNav = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        rightNav.setOpaque(false);

        JButton prevYearBtn = createNavButton("<<", "Previous year");
        JButton prevMonthBtn = createNavButton("<", "Previous month");
        JLabel monthLabel = new JLabel("", SwingConstants.CENTER);
        monthLabel.setFont(monthLabel.getFont().deriveFont(Font.BOLD, 12f));
        JButton nextMonthBtn = createNavButton(">", "Next month");
        JButton nextYearBtn = createNavButton(">>", "Next year");

        leftNav.add(prevYearBtn);
        leftNav.add(prevMonthBtn);
        rightNav.add(nextMonthBtn);
        rightNav.add(nextYearBtn);

        header.add(leftNav, BorderLayout.WEST);
        header.add(monthLabel, BorderLayout.CENTER);
        header.add(rightNav, BorderLayout.EAST);

        JPanel daysGrid = new JPanel(new GridLayout(0, 7, 2, 2));
        daysGrid.setOpaque(false);

        Runnable rebuildGrid = () -> {
            daysGrid.removeAll();
            YearMonth ym = shownMonth[0];
            String monthTitle = ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear();
            monthLabel.setText(monthTitle);

            for (DayOfWeek dow : DayOfWeek.values()) {
                JLabel lbl = new JLabel(dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).substring(0, 2), SwingConstants.CENTER);
                lbl.setFont(lbl.getFont().deriveFont(Font.BOLD, 11f));
                lbl.setForeground(UIManager.getColor("Label.disabledForeground") != null
                    ? UIManager.getColor("Label.disabledForeground") : Color.GRAY);
                daysGrid.add(lbl);
            }

            LocalDate firstOfMonth = ym.atDay(1);
            int leadingBlanks = firstOfMonth.getDayOfWeek().getValue() - 1; // Monday = 1 -> 0 blanks
            for (int i = 0; i < leadingBlanks; i++) {
                daysGrid.add(new JLabel(""));
            }

            Color accent = UIManager.getColor("Component.accentColor") != null
                ? UIManager.getColor("Component.accentColor") : new Color(59, 130, 246);

            int daysInMonth = ym.lengthOfMonth();
            for (int day = 1; day <= daysInMonth; day++) {
                LocalDate date = ym.atDay(day);
                JButton dayBtn = new JButton(String.valueOf(day));
                dayBtn.setMargin(new Insets(2, 2, 2, 2));
                dayBtn.setPreferredSize(new Dimension(28, 24));
                dayBtn.setFocusable(false);
                dayBtn.setFont(dayBtn.getFont().deriveFont(11f));

                if (date.equals(initialDate)) {
                    dayBtn.setBackground(accent);
                    dayBtn.setForeground(Color.WHITE);
                    dayBtn.setOpaque(true);
                } else if (date.equals(today)) {
                    dayBtn.setBorder(BorderFactory.createLineBorder(accent, 1));
                }

                dayBtn.addActionListener(ev -> {
                    textField.setText(date.toString());
                    popup.setVisible(false);
                });
                daysGrid.add(dayBtn);
            }

            daysGrid.revalidate();
            daysGrid.repaint();
            popup.pack();
        };

        prevYearBtn.addActionListener(e -> { shownMonth[0] = shownMonth[0].minusYears(1); rebuildGrid.run(); });
        prevMonthBtn.addActionListener(e -> { shownMonth[0] = shownMonth[0].minusMonths(1); rebuildGrid.run(); });
        nextMonthBtn.addActionListener(e -> { shownMonth[0] = shownMonth[0].plusMonths(1); rebuildGrid.run(); });
        nextYearBtn.addActionListener(e -> { shownMonth[0] = shownMonth[0].plusYears(1); rebuildGrid.run(); });

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));
        footer.setOpaque(false);
        JButton todayBtn = new JButton("Today");
        todayBtn.setFocusable(false);
        todayBtn.setMargin(new Insets(2, 8, 2, 8));
        todayBtn.addActionListener(e -> {
            textField.setText(LocalDate.now().toString());
            popup.setVisible(false);
        });
        JButton clearBtn = new JButton("Clear");
        clearBtn.setFocusable(false);
        clearBtn.setMargin(new Insets(2, 8, 2, 8));
        clearBtn.addActionListener(e -> {
            textField.setText("");
            popup.setVisible(false);
        });
        footer.add(todayBtn);
        footer.add(clearBtn);

        popup.add(header, BorderLayout.NORTH);
        popup.add(daysGrid, BorderLayout.CENTER);
        popup.add(footer, BorderLayout.SOUTH);

        rebuildGrid.run();
        popup.show(this, 0, getHeight());
    }

    private static JButton createNavButton(String text, String tooltip) {
        JButton btn = new JButton(text);
        btn.setToolTipText(tooltip);
        btn.setFocusable(false);
        btn.setMargin(new Insets(1, 5, 1, 5));
        btn.setFont(btn.getFont().deriveFont(11f));
        return btn;
    }

    static LocalDate parseDatePrefix(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.length() < 10) return null;
        try {
            return LocalDate.parse(trimmed.substring(0, 10));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Icon createCalendarIcon(int w, int h) {
        return new Icon() {
            @Override public int getIconWidth() { return w; }
            @Override public int getIconHeight() { return h; }
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color fg = c != null ? c.getForeground() : Color.GRAY;
                if (c != null && !c.isEnabled()) {
                    fg = UIManager.getColor("Label.disabledForeground") != null
                        ? UIManager.getColor("Label.disabledForeground") : Color.GRAY;
                }
                g2.setColor(fg);
                g2.drawRoundRect(x + 1, y + 2, w - 3, h - 4, 2, 2);
                g2.drawLine(x + 1, y + 5, x + w - 2, y + 5);
                g2.drawLine(x + 4, y + 1, x + 4, y + 3);
                g2.drawLine(x + w - 5, y + 1, x + w - 5, y + 3);
                g2.fillRect(x + 4, y + 7, 2, 2);
                g2.fillRect(x + 7, y + 7, 2, 2);
                g2.fillRect(x + 4, y + 10, 2, 2);
                g2.dispose();
            }
        };
    }
}
