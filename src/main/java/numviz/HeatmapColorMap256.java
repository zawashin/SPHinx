package numviz;

/**
 * 256段階のヒートマップ用カラーマップ（暗い紫→青緑→緑→黄）。
 * 末尾の数字は段階数であり、ビット数ではない。
 * 配色の作り方は {@link HeatmapColorMap} を参照すること。
 */
public class HeatmapColorMap256 extends HeatmapColorMap {

    public HeatmapColorMap256() {
        super(256);
    }
}
