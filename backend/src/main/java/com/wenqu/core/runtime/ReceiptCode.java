package com.wenqu.core.runtime;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * 回执码（FIL-14、FIL-15）：三个双字词加两位数字，例如 {@code 清泉-远山-明月-37}。
 * 词表 128 个，组合数 128³ × 100 ≈ 2.1 亿。服务端只保存 {@link #hash} 的结果，码本身不落库。
 */
public final class ReceiptCode {

    /** 自然、水、山、天气类的常用词，每个恰好两个汉字，互不相同。改动会让已发出的码失效，只能追加新版本。 */
    public static final List<String> WORDS = List.of(
            "清泉", "远山", "明月", "白云", "青松", "流水", "春风", "细雨",
            "晨光", "晚霞", "星河", "溪流", "湖光", "山谷", "海浪", "竹林",
            "梅花", "兰草", "秋叶", "冬雪", "朝阳", "夕照", "彩虹", "微风",
            "江帆", "渔舟", "石桥", "古井", "茶香", "书声", "飞鸟", "游鱼",
            "松涛", "柳岸", "荷塘", "稻田", "麦浪", "果园", "花径", "草原",
            "高原", "峡谷", "瀑布", "清潭", "沙洲", "小岛", "港湾", "灯塔",
            "云海", "松果", "霜花", "露珠", "雨后", "雪原", "冰川", "暖阳",
            "春水", "夏荷", "秋月", "冬梅", "青山", "绿水", "蓝天", "白鹭",
            "黄莺", "燕子", "蜻蜓", "蝴蝶", "萤火", "松鼠", "小鹿", "白鹤",
            "云雀", "海鸥", "山泉", "林间", "月光", "星光", "晴空", "天边",
            "远方", "原野", "田园", "村庄", "小径", "长桥", "河畔", "湖心",
            "江南", "塞北", "山顶", "海角", "云端", "雨巷", "风铃", "风筝",
            "竹笛", "琴声", "墨香", "砚台", "画卷", "诗行", "灯火", "炊烟",
            "晨雾", "晚风", "清风", "和风", "甘霖", "春雷", "秋霜", "瑞雪",
            "新芽", "嫩柳", "红枫", "银杏", "桂花", "菊香", "水仙", "樱花",
            "桃林", "杏花", "梨花", "海棠", "芦苇", "浮萍", "睡莲", "青苔");

    private static final Set<String> WORD_SET = Set.copyOf(WORDS);
    private static final String SALT = "wenqu-receipt:v1:";
    /** 可以当分隔符的字符，写法宽松，方便手抄后输入。 */
    private static final String SEPARATORS = "-－—–·";

    private ReceiptCode() {
    }

    /** 生成一个规范形式的回执码。正式环境传 SecureRandom。 */
    public static String generate(RandomGenerator random) {
        return WORDS.get(random.nextInt(WORDS.size())) + "-"
                + WORDS.get(random.nextInt(WORDS.size())) + "-"
                + WORDS.get(random.nextInt(WORDS.size())) + "-"
                + String.format("%02d", random.nextInt(100));
    }

    /**
     * 把用户输入整理成规范形式 {@code 词-词-词-数字}。接受各种横线、间隔号、空白或不写分隔符，
     * 全角数字转半角。词不在词表里或数字不是两位时返回空。
     */
    public static Optional<String> normalize(String input) {
        if (input == null) {
            return Optional.empty();
        }
        StringBuilder compact = new StringBuilder();
        input.codePoints().forEach(c -> {
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || SEPARATORS.indexOf(c) >= 0) {
                return;
            }
            if (c >= '０' && c <= '９') {
                c = c - '０' + '0';
            }
            compact.appendCodePoint(c);
        });
        // 词表里全是两个基本平面汉字，规范形式恰好 8 个 char。
        String text = compact.toString();
        if (text.length() != 8) {
            return Optional.empty();
        }
        String[] words = {text.substring(0, 2), text.substring(2, 4), text.substring(4, 6)};
        String digits = text.substring(6);
        for (String word : words) {
            if (!WORD_SET.contains(word)) {
                return Optional.empty();
            }
        }
        if (!(isAsciiDigit(digits.charAt(0)) && isAsciiDigit(digits.charAt(1)))) {
            return Optional.empty();
        }
        return Optional.of(String.join("-", words) + "-" + digits);
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** 规范形式的哈希，64 位十六进制。调用方先 normalize。 */
    public static String hash(String canonical) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((SALT + canonical).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }
}
