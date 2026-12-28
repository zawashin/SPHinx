package numviz;

import java.awt.*;

/**
 * @author Shin-Ichiro Serizawa <zawashin@outlook.com>
 */
public class FrenchCoolWarm8bit extends ColorMap {

    public FrenchCoolWarm8bit() {
        numColors = 256;
        colors = new Color[numColors + 2];
        white = numColors;
        black = numColors + 1;

        for (int i = 0; i < numColors / 2; i++) {
            double t = (2.0 * i) / (numColors - 1);
            double tSin = 0.5 * (1 - Math.cos(Math.PI * t)); // Non-linear transformation

            // Interpolate RGB values
            int r = (int) (tSin * 255);
            int g = (int) (tSin * 255);
            int b = 255; // Blue is constant
            colors[i] = new Color(r, g, b);
        }
        for (int i = numColors / 2; i < numColors; i++) {
            /*
            double t = 1.0 - (2.0 * (i - numColors/2)) / (numColors - 1);
            int r = 255; // Blue is constant
            int g = (int) (t * 255);
            int b = (int) (t * 255);

             */

            double t = (double) (i - 128) / (numColors - 1);

            // Apply sinusoidal interpolation
            double tSin = (1 - Math.cos(Math.PI * t)); // Non-linear transformation

            // Interpolate RGB values
            int r = 255;
            int g = 255 - (int) (tSin * 255); // Green peaks at the center
            int b = 255 - (int) (tSin * 255); // Green peaks at the center
            //int b = (int) ((1 - tSin) * 255);
            colors[i] = new Color(r, g, b);
        }

        colors[white] = new Color(255, 255, 255);
        colors[black] = new Color(0, 0, 0);
    }
}
