package numviz;

import java.awt.*;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */
public class RainbowNbit extends ColorMap {

    /**
     *
     */
    public RainbowNbit(int n) {
        numColors = (int) Math.pow(2, n);
        colors = new Color[numColors + 2];
        blue = 0;
        green = numColors / 2;
        red = numColors - 1;
        white = numColors;
        black = numColors + 1;

        for (int i = 0; i < numColors; i++) {
            int r, g, b;
            double level = (double) i / (numColors - 1);
            double weighted = Math.cos(4.0 * Math.PI * level);
            int col_val = (int) ((-weighted / 2.0 + 0.5) * numColors * (256 / numColors));
            if (level > 1.0) { // 赤
                r = 255;
                g = 0;
                b = 0;
            } // 赤
            else if (level >= 0.75) { // 黄～赤
                r = 255;
                g = col_val;
                b = 0;
            } // 黄～赤
            else if (level >= 0.5) { // 緑～黄
                r = col_val;
                g = 255;
                b = 0;
            } // 緑～黄
            else if (level >= 0.25) { // 水～緑
                r = 0;
                g = 255;
                b = col_val;
            } // 水～緑
            else {// 青～水
                r = 0;
                g = col_val;
                b = 255;
            } // 青～水
            colors[i] = new Color(r, g, b);
        }
        colors[white] = new Color(255, 255, 255);
        colors[black] = new Color(0, 0, 0);
    }
}
