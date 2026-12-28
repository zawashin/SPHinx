package numviz;

/**
 * 256段階の黒→灰→白カラーマップ（低 #000000 → 中 #808080 → 高 #FFFFFF）。
 * 末尾の数字は段階数であり、ビット数ではない。
 * 明度が単調に増える。単調量の表示とグレースケール印刷に向く。
 * 生成方法は {@link ThreePointColorMap} を参照すること。
 */
public class BlackGrayWhiteColorMap256 extends ThreePointColorMap {

    public BlackGrayWhiteColorMap256() {
        super(256, new int[] {0x00, 0x00, 0x00}, new int[] {0x80, 0x80, 0x80}, new int[] {0xFF, 0xFF, 0xFF});
    }
}
