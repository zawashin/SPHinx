package sph.common;

import java.io.BufferedWriter;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * CSV先頭のメタ情報（# key: value）と自由コメント（# text）の共通処理。
 * 読み込み側は # で始まる行を読み飛ばすため、メタ情報が無い旧CSVも
 * そのまま読める。メタ情報は任意であり、書く場合だけ行が増える。
 */
public final class CsvMeta {
    private CsvMeta() {
    }

    /** "# key: value" 行を書く。 */
    public static void write(BufferedWriter writer, String key, String value)
            throws IOException {
        writer.write("# " + key + ": " + value + "\n");
    }

    /** "# text" 行を書く。 */
    public static void writeComment(BufferedWriter writer, String text)
            throws IOException {
        writer.write("# " + text + "\n");
    }

    public static boolean isMetaLine(String line) {
        return line != null && line.startsWith("#");
    }

    /**
     * "# key: value" 行からメタ情報を取り出す。該当しなければ空のMap。
     * 既存の "# key=value ..." 形式の条件行は対象外で、従来どおり
     * 読み込み側が個別に解釈する。
     */
    public static Map<String, String> parse(String line) {
        Map<String, String> meta = new LinkedHashMap<>();
        if (!isMetaLine(line)) {
            return meta;
        }
        String body = line.substring(1).trim();
        int colon = body.indexOf(": ");
        if (colon > 0) {
            meta.put(body.substring(0, colon).trim(),
                    body.substring(colon + 2).trim());
        }
        return meta;
    }
}
