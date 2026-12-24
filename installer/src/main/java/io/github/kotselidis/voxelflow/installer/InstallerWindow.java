package io.github.kotselidis.voxelflow.installer;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.stream.Collectors;

/** One page: what to install, how far it is, and what to do next. */
final class InstallerWindow extends JPanel {
    private final Installation installation;
    private final Map<Model, JCheckBox> choices = new EnumMap<>(Model.class);
    private final JLabel status = new JLabel(" ");
    private final JProgressBar bar = new JProgressBar(0, 1000);
    private final JButton install = new JButton();
    private final JButton remove = new JButton("Remove");
    private final JButton cancel = new JButton("Cancel");
    private volatile boolean cancelled;

    InstallerWindow(Installation installation, Contents contents) {
        super(new BorderLayout(0, 18));
        this.installation = installation;
        setBorder(BorderFactory.createEmptyBorder(24, 28, 20, 28));

        JLabel title = new JLabel("VoxelFlow " + contents.version());
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        JPanel name = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        name.add(new JLabel(logo(56)));
        name.add(Box.createHorizontalStrut(14));
        name.add(title);
        JComponent top = column(name, Box.createVerticalStrut(6), text("Villagers who listen, talk and learn whom to trust, for Minecraft "
                + contents.minecraft() + ". This adds a profile to the Minecraft launcher and leaves your other profiles and worlds alone."));
        add(top, BorderLayout.NORTH);

        JComponent list = column();
        boolean first = !installation.isInstalled();
        for (Model m : Model.values()) {
            JCheckBox box = new JCheckBox(String.format(Locale.ROOT, "%s (%s)", m.title, size(m.size())), first || installation.has(m));
            box.setFont(box.getFont().deriveFont(Font.BOLD));
            choices.put(m, box);
            JComponent detail = text(m.description);
            detail.setBorder(BorderFactory.createEmptyBorder(0, 26, 12, 0));
            list.add(left(box));
            list.add(left(detail));
        }
        add(list, BorderLayout.CENTER);

        bar.setVisible(false);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(cancel);
        buttons.add(remove);
        buttons.add(install);
        add(column(status, Box.createVerticalStrut(6), bar, Box.createVerticalStrut(12), buttons), BorderLayout.SOUTH);

        install.addActionListener(e -> run(true));
        remove.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(this, "Remove VoxelFlow and its models? Your worlds and settings stay.", "VoxelFlow",
                    JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                run(false);
            }
        });
        cancel.addActionListener(e -> cancelled = true);
        idle();
    }

    static void open(Contents contents) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException e) {
                // The default look will do.
            }
            String unsupported = Installation.unsupported();
            if (unsupported != null) {
                JOptionPane.showMessageDialog(null, unsupported, "VoxelFlow", JOptionPane.ERROR_MESSAGE);
                return;
            }
            JFrame frame = new JFrame("VoxelFlow Installer");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(new InstallerWindow(new Installation(Installation.defaultFolder(), contents), contents));
            frame.pack();
            frame.setResizable(false);
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }

    private void run(boolean installing) {
        if (Installation.isLauncherRunning()) {
            status.setText("Please close the Minecraft launcher first.");
            return;
        }
        Set<Model> models = choices.entrySet().stream().filter(c -> c.getValue().isSelected()).map(Map.Entry::getKey).collect(Collectors.toSet());
        cancelled = false;
        busy(installing);
        Thread worker = new Thread(() -> {
            String result;
            try {
                if (installing) {
                    installation.install(models, new WindowProgress());
                    result = "Done. Open the Minecraft launcher and choose the VoxelFlow profile.";
                } else {
                    installation.remove();
                    result = "VoxelFlow was removed.";
                }
            } catch (CancellationException e) {
                result = "Stopped. Install again to continue where this stopped.";
            } catch (IOException e) {
                result = Main.explain(e);
            } catch (InterruptedException | RuntimeException e) {
                result = "Something went wrong: " + e;
            }
            String shown = result;
            SwingUtilities.invokeLater(() -> {
                idle();
                status.setText("<html><body style='width: 340px'>" + shown.replace("<", "&lt;") + "</body></html>");
                Component window = SwingUtilities.getWindowAncestor(this);
                if (window instanceof JFrame frame) {
                    frame.pack();
                }
            });
        }, "installer");
        worker.setDaemon(true);
        worker.start();
    }

    private void busy(boolean installing) {
        choices.values().forEach(c -> c.setEnabled(false));
        install.setEnabled(false);
        remove.setEnabled(false);
        cancel.setVisible(installing);
        bar.setValue(0);
        bar.setVisible(true);
        status.setText(installing ? "Preparing" : "Removing");
    }

    private void idle() {
        boolean installed = installation.isInstalled();
        choices.values().forEach(c -> c.setEnabled(true));
        install.setText(installed ? "Update" : "Install");
        install.setEnabled(true);
        remove.setEnabled(true);
        remove.setVisible(installed);
        cancel.setVisible(false);
        bar.setVisible(false);
    }

    private final class WindowProgress implements Progress {
        private String step = "";

        @Override
        public void step(String what) {
            step = what;
            SwingUtilities.invokeLater(() -> status.setText(what));
        }

        @Override
        public void bytes(long done, long total) {
            if (cancelled) {
                throw new CancellationException();
            }
            SwingUtilities.invokeLater(() -> {
                bar.setValue((int) (1000 * done / total));
                status.setText(step + " (" + size(done) + " of " + size(total) + ")");
            });
        }
    }

    /** Drawn at whatever sharpness the display has. */
    private static Icon logo(int size) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(Contents.icon()));
            return new ImageIcon(new BaseMultiResolutionImage(scaled(image, size), scaled(image, size * 2)));
        } catch (IOException e) {
            return null;
        }
    }

    private static Image scaled(BufferedImage image, int size) {
        BufferedImage result = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(image, 0, 0, size, size, null);
        g.dispose();
        return result;
    }

    private static String size(long bytes) {
        return bytes >= 1_000_000_000 ? String.format(Locale.ROOT, "%.1f GB", bytes / 1e9) : Math.round(bytes / 1e6) + " MB";
    }

    private static JComponent text(String words) {
        return new JLabel("<html><body style='width: 340px'>" + words + "</body></html>");
    }

    private static JComponent column(Component... parts) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        for (Component c : parts) {
            panel.add(c instanceof JComponent j ? left(j) : c);
        }
        return panel;
    }

    private static JComponent left(JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        if (c instanceof JProgressBar) {
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        }
        return c;
    }
}
