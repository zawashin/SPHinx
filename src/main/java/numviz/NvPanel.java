package numviz;

import javax.swing.*;
import java.awt.*;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */

public class NvPanel<T> extends JPanel {

    protected NvPainter<T> painter;
    protected Image bufferedImage;

    public NvPanel(NvPainter<T> painter) {
        this.painter = painter;
        this.bufferedImage = painter.getBufferedImage();
        setPreferredSize(
                new Dimension(painter.getWidth(), painter.getHeight())
        );
        setDoubleBuffered(true); // 念のため
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        g.drawImage(painter.getBufferedImage(), 0, 0, getWidth(), getHeight(),
                null);
    }

    public void saveImageAsPng(String filePath) {
        painter.saveImageAsPng(filePath);
    }

    public void render() {
        painter.render();
    }
}

