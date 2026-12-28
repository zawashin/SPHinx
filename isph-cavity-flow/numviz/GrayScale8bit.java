package numviz;

import java.awt.*;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */
public class GrayScale8bit extends ColorMap {

    public GrayScale8bit() {
        numColors = 256;
        colors = new Color[numColors];
        white = numColors - 1;
        black = 0;

        for (int i = 0; i < numColors; i++) {
            // Interpolate RGB values
            int r = i;
            int g = i;
            int b = i;
            colors[i] = new Color(r, g, b);
        }
    }
}
