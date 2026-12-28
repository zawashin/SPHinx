/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */
package numviz;

import java.awt.*;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */
public abstract class ColorMap {
    protected int numColors;
    protected Color[] colors;
    protected int blue, green, red;
    protected int black, white;

    public int getNumColors() {
        return numColors;
    }

    public Color[] getColors() {
        return (colors);
    }

    public Color getColor(int i) {
        return (colors[i]);
    }

    public Color getWhite() {
        return (colors[white]);
    }

    public Color getBlack() {
        return (colors[black]);
    }

    public Color getBlue() {
        return (colors[blue]);
    }

    public Color getGreen() {
        return (colors[green]);
    }

    public Color getRed() {
        return (colors[red]);
    }

}
