package numviz;

/**
 * 256段階の青→シアン→緑→黄→赤カラーマップ
 * （青 #0000FF → シアン #00FFFF → 緑 #00FF00 → 黄 #FFFF00 → 赤 #FF0000）。
 * 末尾の数字は段階数であり、ビット数ではない。
 * 低値が青、中間値が緑、高値が赤で、途中はシアンと黄を経て明るく変化する。
 * 大きさの表示に向く。生成方法は {@link ThreePointColorMap} を参照すること。
 */
public class BlueGreenRedColorMap256 extends ThreePointColorMap {

    public BlueGreenRedColorMap256() {
        super(256,
                new int[][] {
                    {0x00, 0x00, 0xFF},
                    {0x00, 0xFF, 0xFF},
                    {0x00, 0xFF, 0x00},
                    {0xFF, 0xFF, 0x00},
                    {0xFF, 0x00, 0x00},
                },
                new double[] {0.0, 0.25, 0.5, 0.75, 1.0});
    }
}
