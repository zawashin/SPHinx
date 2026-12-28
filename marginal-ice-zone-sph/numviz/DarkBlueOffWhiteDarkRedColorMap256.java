package numviz;

/**
 * 256段階の濃い青→オフホワイト→濃い赤カラーマップ（低 #1F3A93 → 中 #F7F3E8 → 高 #A52A2A）。
 * 末尾の数字は段階数であり、ビット数ではない。
 * 符号付き量の発散型（diverging）配色である。既存の FrenchCoolWarm8bit（純青→純白→純赤）のような鮮やかさを避け、両端を黒みがかった青と赤、中央をオフホワイトにした。
 * 生成方法は {@link ThreePointColorMap} を参照すること。
 */
public class DarkBlueOffWhiteDarkRedColorMap256 extends ThreePointColorMap {

    public DarkBlueOffWhiteDarkRedColorMap256() {
        super(256, new int[] {0x1F, 0x3A, 0x93}, new int[] {0xF7, 0xF3, 0xE8}, new int[] {0xA5, 0x2A, 0x2A});
    }
}
