package numviz;
/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */
public abstract class NvPainter<T> {

    protected final String png = "png";
    protected T object;
    protected BufferedImage frontImage;
    protected BufferedImage backImage;
    protected ColorMap colorMap;
    protected Color backGroundColor;
    protected String dataPath;
    protected int width;
    protected int height;
    protected double xMax, xMin, yMax, yMin, dmax;
    protected double x0, y0;
    protected double scale;
    protected int xOffset, yOffset;
    protected Graphics2D g2;


    /**
     * @param width
     * @param height
     * @param object
     */
    public NvPainter(int width, int height, T object) {
        this(width, height, object, new Rgb8bit());
    }

    /**
     * @param width
     * @param height
     * @param object
     * @param colorMap
     */
    public NvPainter(int width, int height, T object, ColorMap colorMap) {
        this.object = object;
        this.width = width;
        this.height = height;
        frontImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        backImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        this.colorMap = colorMap;
        backGroundColor = colorMap.getWhite();
        g2 = backImage.createGraphics();
        applyRenderingHints(g2);
    }

    protected void applyRenderingHints(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
                RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    /**
     * @param backGroundColor
     */
    public void setBackGroundColor(Color backGroundColor) {
        this.backGroundColor = backGroundColor;
    }

    /**
     * @param colorMap
     */
    public void setColorMap(ColorMap colorMap) {
        this.colorMap = colorMap;
    }

    /**
     * @param dataPath
     */
    public void setDataPath(String dataPath) {
        this.dataPath = dataPath;
    }

    /**
     * @return
     */
    public int getWidth() {
        return width;
    }

    /**
     * @return
     */
    public int getHeight() {
        return height;
    }

    /**
     * @return
     */
    public BufferedImage getBufferedImage() {
        return frontImage;
    }

    public double getX0() {
        return x0;
    }

    public void setX0(double x0) {
        this.x0 = x0;
    }

    public int getXoffset() {
        return xOffset;
    }

    public void setXoffset(int xOffset) {
        this.xOffset = xOffset;
    }

    public double getY0() {
        return y0;
    }

    public void setY0(double y0) {
        this.y0 = y0;
    }

    /**
     * @return
     */
    public int getYoffset() {
        return yOffset;
    }

    /**
     * @param yOffset
     */
    public void setYoffset(int yOffset) {
        this.yOffset = yOffset;
    }

    public abstract void render();

    /**
     * @param g
     */
    public void clear(Graphics g) {
        g.setColor(backGroundColor);
        g.fillRect(0, 0, width, height);
    }

    public void swap() {
        BufferedImage tmp = frontImage;
        frontImage = backImage;
        backImage = tmp;
        g2.dispose();
        g2 = backImage.createGraphics();
        applyRenderingHints(g2);
    }

    /**
     * @param g
     */
    public void fillWhite(Graphics g) {
        g.setColor(Color.white);
        g.fillRect(0, 0, width, height);
    }

    /**
     * @param g
     */
    public void fillBlack(Graphics g) {
        g.setColor(colorMap.getBlack());
        g.fillRect(0, 0, width, height);
    }

    /**
     * @param dataPath
     */
    public void saveImageAsPng(String dataPath) {
        if (dataPath.endsWith(".png")) {
            this.dataPath = dataPath;
        } else {
            this.dataPath = dataPath + "." + png;
        }
        try {
            ImageIO.write(frontImage, png, new File(this.dataPath));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public int[] getXY(double x, double y) {
        int xc = xOffset + (int) (scale * x);
        int yc = yOffset - (int) (scale * y);
        return new int[]{xc, yc};
    }

}
