package com.moyue.reader;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.text.Html;
import android.util.Base64;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 墨阅本地书籍解析器：TXT 编码识别、自动分章、EPUB 元数据/封面/目录解析、HTML 正文提取。
 * 所有解析均在本地完成，不依赖网络与第三方库。
 */
public class BookParser {

    public static class Chapter {
        public String title;
        public String content;

        public Chapter(String title, String content) {
            this.title = title;
            this.content = content;
        }
    }

    public static class Result {
        public String title = "";
        public String author = "";
        public String format = "TXT";
        public String chapterMode = "auto";
        public String coverDataUrl = "";
        public String accentColor = "";
        public List<Chapter> chapters = new ArrayList<>();
        public int totalChars = 0;
    }

    public static class SplitResult {
        public List<Chapter> chapters = new ArrayList<>();
        public String mode = "auto";
        public int totalChars = 0;
    }

    private static final Pattern P_CN = Pattern.compile(
            "^(?:正文\\s*)?第\\s*[0-9０-９零〇一二三四五六七八九十百千万两]{1,12}\\s*[章节回卷部篇集幕](?:\\s*[、.．:：\\-—·]?\\s*.*)?$");
    private static final Pattern P_SPECIAL = Pattern.compile(
            "^(序章|序言|自序|前言|引子|楔子|尾声|后记|终章|番外|附录|跋)(?:\\s*[：:、.．\\-—·]\\s*.*|\\s+.*)?$");
    private static final Pattern P_EN = Pattern.compile(
            "^(?i:chapter|part|book)\\s+(?:[0-9]+|[IVXLCDM]+)(?:\\s*[:：.．\\-—]\\s*.*|\\s+.*)?$");
    private static final Pattern P_VOLUME = Pattern.compile(
            "^卷\\s*[0-9０-９零〇一二三四五六七八九十百]+(?:\\s*[：:、.．\\-—·]?\\s*.*)?$");
    private static final Pattern P_MD = Pattern.compile("^#{1,3}\\s+(.+?)\\s*#*$");

    private static final String TERMINAL = "。！？!?…：:；;”’」』）)】》〉.";

    private static final String COMMON_CHARS =
            "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里用道行所然家种事成方多经么去法学如都同现当没动面起看定天分还进好小部其些主样理心她本前开但因只从想实日军者意无力它与长把机十民第公此已工使情明性知全三又关点正业外将两高间由问很最重并物手应战向头文体政美相见被利什二等产或新己制身果加西斯月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比员解水名真论处走义各入几口认条平系气题活尔更别打女变四神总何电数安少报才结反受目太量再感建务做接必场件计管期市直德资命山金指克许统区保至队形社便空决治展马科司五基眼书非则听白却界达光放强即像难且权思王象完设式色路记南品住告类求据程北边死张该交规万取拉格望觉术领共确传师观清今切院让识候带导争运笑飞风步改收根干造言联持组每济车亲极林服快办议往元英士证近失转夫令准布始怎呢存未远叫台单影具罗字爱击流备兵连调深商算质团集百需价花党华城石级整府离况亚请技际约示复病息究线似官火断精满支视消越器容照须九增研写称企八功吗包片史委乎查轻易早曾除农找装广显吧阿李标谈吃图念六引历首医局突专费号尽另周较注语仅考落青随选列武红响虽推势参希古众构房半节土投某案黑维革划敌致陈律足态护七兴派孩验责营星够章音跟志底站严巴例防族供效续施留讲型料终答紧黄绝奇察母京段依批群项故按河米围江织害斗双境客纪采举杀攻父苏密低朝友诉止细愿千值仍男钱破网热助倒育属坐帝限船脸职速刻乐否刚威毛状率甚独球般普怕弹校苦创假久错承印晚兰试股拿脑预谁益阳若哪微尼继送急血惊伤素药适波夜省初喜卫源食险待述陆习置居劳财环排福纳欢雷警获模充负云停木游龙树疑层冷洲冲射略范竟句室异激汉村哈策演简卡罪判担州静退既衣您宗积余痛检差富灵协角占配征修皮挥胜降阶审沉坚善妈刘读啊超免压银买皇养怀执副乱抗犯追帮宣佛岁航优怪香著田铁控税左右份穿艺背阵草脚概恶块顿敢守酒岛托央户烈洋哥索胡款靠评版宝座释景顾弟登货互付伯慢欧换闻危忙核暗姐介坏讨丽良序升监临亮露永呼味野架域沙掉括舰鱼杂误湾吉减编楚肯测败屋跑梦散温困剑渐封救贵枪缺楼县尚毫移娘朋画班智亦耳恩短掌恐遗固席松秘谢鲁遇康虑幸均销钟诗藏赶剧票损忽巨炮旧端探湖录叶春乡附吸予礼港雨呀板庭妇归睛饭额含顺输摇招婚脱补谓督毒油疗旅泽材灭逐莫笔亡鲜词圣择寻厂睡博烟授诺伦岸奥唐卖俄炸载洛健堂旁宫喝借君禁阴园谋避抓荣姑孙逃牙束跳顶玉镇雪午练迫爷篇肉嘴馆遍凡础洞卷坦牛宁纸诸训私庄祖丝翻暴森塔默握戏隐熟骨访弱蒙歌店鬼软典欲萨伙遭盘爸扩盖弄雄稳忘亿刺拥徒姆杨齐赛趣曲刀床迎冰虚玩析窗醒妻透购替塞努休虎扬途侵刑绿兄迅套贸毕唯谷轮库迹尤竞街促延震弃甲伟麻川申缓潜闪售灯针哲络抵朱埃抱鼓植纯夏忍页杰筑折郑贝尊吴秀混臣雅振染盛怒舞圆搞狂措姓残秋培迷诚宽宇猛摆梅毁伸摩盟末乃悲拍丁赵硬麦蒋操耶阻订彩抽赞魔纷沿喊违妹浪汇币丰蓝殊献桌啦瓦莱援译夺汽烧距裁偏符勇触课敬哭懂墙召罚侠厅拜巧侧韩冒债曼融惯享戴童犹乘挂奖绍厚纵障讯涉彻刊丈爆乌役描洗玛患妙镜唱烦签仙彼弗症仿倾牌陷鸟轰咱菜闭奋庆撤泪茶疾缘播朗杜奶季丹狗尾仪偷奔珠虫驻孔宜艾桥淡翼恨繁寒伴叹旦愈潮粮缩罢聚径恰挑袋灰捕徐珍幕映裂泰隔启尖忠累炎暂估泛荒偿横拒忆孤鼻闹羊呆厉衡胞零穷舍码赫婆魂灾洪腿胆津俗辩胸晓劲贫仁偶辑邦恢赖圈摸仰润堆碰艇稍迟辆废净凶署壁御奉旋冬矿抬蛋晨伏吹鸡倍糊秦盾杯租骑乏隆诊奴摄丧污渡旗甘耐凭扎抢绪粗肩梁幻菲皆碎宙叔岩荡综爬荷悉蒂返井壮薄悄扫敏碍殖详迪矛霍允幅撒剩凯颗骂赏液番箱贴漫酸郎腰舒眉忧贸這們個來說時會為與學國對開關後裡過還進發經麼樣點電沒車東見話語書讀寫長間問題實際體現當於從將無義動務氣樂頭題熱愛門聲親覺獨聽風飛遠誰讓認識記講論處種總錢銀歲歸嗎呢吧您妳";

    // ------------------------------------------------------------------ 文本解码

    public static String decodeText(byte[] data) throws IOException {
        if (data == null || data.length == 0) throw new IOException("文件内容为空");
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return new String(data, 3, data.length - 3, StandardCharsets.UTF_8);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16LE);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16BE);
        }
        // UTF-8 严格校验
        try {
            CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            String s = dec.decode(ByteBuffer.wrap(data)).toString();
            if (textQuality(s) > 0.35) return s;
        } catch (CharacterCodingException ignored) {
        }
        // 无 BOM 的 UTF-16 检测
        int sample = Math.min(data.length, 8192);
        int nullEven = 0, nullOdd = 0;
        for (int i = 0; i < sample; i++) {
            if (data[i] == 0) {
                if (i % 2 == 0) nullEven++; else nullOdd++;
            }
        }
        List<Charset> candidates = new ArrayList<>();
        if (nullOdd > sample / 8 && nullEven < sample / 30) candidates.add(StandardCharsets.UTF_16LE);
        if (nullEven > sample / 8 && nullOdd < sample / 30) candidates.add(StandardCharsets.UTF_16BE);
        candidates.add(Charset.forName("GB18030"));
        candidates.add(Charset.forName("Big5"));
        String best = null;
        double bestScore = -1e9;
        for (Charset cs : candidates) {
            String s = new String(data, cs);
            double sc = textScore(s);
            if (sc > bestScore) {
                bestScore = sc;
                best = s;
            }
        }
        if (best == null || controlRatio(best) > 0.08) {
            throw new IOException("不是有效的文本文件，请选择 TXT 或 EPUB 电子书");
        }
        return best;
    }

    private static double textQuality(String s) {
        int n = Math.min(s.length(), 6000);
        if (n == 0) return 0;
        int good = 0, bad = 0;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t' || c >= 32) {
                if (c == '\uFFFD' || (c >= 0xE000 && c <= 0xF8FF) || c < 32) bad++; else good++;
            } else bad++;
        }
        return good / (double) (good + bad);
    }

    private static double controlRatio(String s) {
        int n = Math.min(s.length(), 8000);
        if (n == 0) return 1;
        int bad = 0;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if ((c < 32 && c != '\n' && c != '\r' && c != '\t') || c == '\uFFFD') bad++;
        }
        return bad / (double) n;
    }

    private static double textScore(String s) {
        int n = Math.min(s.length(), 6000);
        if (n == 0) return -1e9;
        double score = 0;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '\uFFFD') { score -= 12; continue; }
            if ((c < 32 && c != '\n' && c != '\r' && c != '\t') || (c >= 0xE000 && c <= 0xF8FF)) { score -= 6; continue; }
            if (c >= 0x4E00 && c <= 0x9FFF) {
                score += COMMON_CHARS.indexOf(c) >= 0 ? 1.2 : 0.25;
            } else if ("，。！？；：“”‘’、（）《》—…".indexOf(c) >= 0) score += 1.6;
            else if (c == ' ' || c == '\n' || c == '\r' || c == '\t') score += 0.1;
            else if (c >= 32 && c < 127) score += 0.25;
            else if (c >= 0x3000 && c <= 0x303F) score += 0.5;
        }
        return score / n;
    }

    public static String normalizeText(String s) {
        if (s == null) return "";
        String t = s.replace("\r\n", "\n").replace('\r', '\n');
        t = t.replace("\uFEFF", "").replace("\u200B", "").replace("\u200C", "").replace("\u200D", "").replace("\u0000", "");
        t = t.replace('\u00A0', ' ');
        StringBuilder sb = new StringBuilder(t.length());
        int emptyRun = 0;
        for (String line : t.split("\n", -1)) {
            String l = line.replaceAll("[ \\t\\x0B\\f]+$", "").replaceAll("^[ \\t]+", "");
            if (l.isEmpty()) {
                emptyRun++;
                if (emptyRun <= 2) sb.append('\n');
            } else {
                emptyRun = 0;
                sb.append(l).append('\n');
            }
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ 分章

    private static String localName(String name) {
        if (name == null) return "";
        int i = name.indexOf(':');
        return i >= 0 ? name.substring(i + 1) : name;
    }

    public static String normalizeHeadingLine(String rawLine) {
        return rawLine == null ? "" : rawLine.replace('\u3000', ' ').replaceAll("\\s+", " ").trim();
    }

    /** 判断一行是否为章节标题；是则返回清洗后的标题，否则返回 null。 */
    public static String headingTitle(String rawLine) {
        if (rawLine == null) return null;
        String line = rawLine.trim().replace('\u3000', ' ');
        if (line.isEmpty() || line.length() > 80) return null;
        Matcher md = P_MD.matcher(line);
        if (md.matches()) {
            String t = md.group(1).trim();
            return t.length() <= 46 ? t : null;
        }
        line = line.replaceAll("\\s+", " ");
        // 明显的句子不是标题
        if (line.contains("。") || line.endsWith("，") || line.endsWith(",") || line.endsWith("；") || line.endsWith(";")
                || line.endsWith("：") || line.endsWith(":") || line.endsWith("、")) return null;
        Matcher cn = P_CN.matcher(line);
        if (cn.matches()) {
            if (line.length() > 46) return null;
            String t = line;
            if (t.startsWith("正文")) t = t.substring(2).trim();
            return t.isEmpty() ? null : t;
        }
        Matcher sp = P_SPECIAL.matcher(line);
        if (sp.matches()) {
            if (line.length() > 30) return null;
            return line;
        }
        Matcher en = P_EN.matcher(line);
        if (en.matches()) {
            if (line.length() > 70) return null;
            return line;
        }
        Matcher vol = P_VOLUME.matcher(line);
        if (vol.matches()) {
            if (line.length() > 34) return null;
            return line;
        }
        return null;
    }

    /** 以章节标题切分；保留章节标题前的长序言。 */
    private static SplitResult splitAuto(String normalized, boolean allowSizeFallback) {
        String[] lines = normalized.split("\n", -1);
        List<int[]> headingPos = new ArrayList<>(); // {lineIndex}
        List<String> headingNames = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String t = headingTitle(lines[i]);
            if (t != null) {
                // 标题上一行非空且不是标题时，仍接受（部分文本标题紧跟正文）
                headingPos.add(new int[]{i});
                headingNames.add(t);
            }
        }
        if (headingPos.isEmpty()) {
            // 散文集/诗文集常见写法：没有“第X章”，而是以独立成段的短标题分篇（如“桃花源记”“饮酒·其五”）。
            List<int[]> altPos = new ArrayList<>();
            List<String> altNames = new ArrayList<>();
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.isEmpty() || !titleLike(line)) continue;
                boolean prevBlank = i == 0 || lines[i - 1].trim().isEmpty();
                boolean nextBlank = i == lines.length - 1 || lines[i + 1].trim().isEmpty();
                if (prevBlank && nextBlank) {
                    altPos.add(new int[]{i});
                    altNames.add(line);
                }
            }
            if (altPos.size() >= 3) {
                headingPos = altPos;
                headingNames = altNames;
            } else {
                if (allowSizeFallback) return splitBySize(normalized);
                SplitResult r = new SplitResult();
                List<Chapter> one = new ArrayList<>();
                one.add(new Chapter("正文", buildContent(lines, 0, lines.length, true)));
                r.chapters = one;
                r.mode = "auto";
                r.totalChars = totalChars(one);
                return r;
            }
        }
        if (headingPos.size() > 4000) {
            // 标题过多通常是误判（例如目录页），回退到按字数分节
            SplitResult r = splitBySize(normalized);
            if (allowSizeFallback) { r.mode = "fallback"; return r; }
        }
        SplitResult r = new SplitResult();
        r.mode = "auto";
        int first = headingPos.get(0)[0];
        if (first > 0) {
            String prefix = buildContent(lines, 0, first, true);
            int pChars = countChars(prefix);
            if (pChars >= 100) r.chapters.add(new Chapter("前言", prefix));
        }
        for (int h = 0; h < headingPos.size(); h++) {
            int start = headingPos.get(h)[0] + 1;
            int end = h + 1 < headingPos.size() ? headingPos.get(h + 1)[0] : lines.length;
            String content = buildContent(lines, start, end, true);
            if (countChars(content) > 0) {
                r.chapters.add(new Chapter(headingNames.get(h), content));
            }
        }
        if (r.chapters.isEmpty()) {
            SplitResult s = splitBySize(normalized);
            if (allowSizeFallback) s.mode = "fallback";
            return s;
        }
        r.totalChars = totalChars(r.chapters);
        return r;
    }

    /** 判断一行是否像独立成篇的短标题（无句读、2~16 个汉字/字母/数字，可含间隔号）。 */
    private static boolean titleLike(String line) {
        if (line == null) return false;
        String t = line.trim();
        int len = t.length();
        if (len < 2 || len > 16) return false;
        boolean hasWord = false;
        for (int i = 0; i < len; i++) {
            char c = t.charAt(i);
            boolean han = (c >= 0x3400 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF);
            boolean letterOrDigit = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            boolean joiner = c == '·' || c == '・' || c == '-' || c == '—' || c == ' ';
            if (!(han || letterOrDigit || joiner)) return false;
            if (han || letterOrDigit) hasWord = true;
        }
        return hasWord;
    }

    /** 按约 3200 字一节切分，不截断段落。 */
    private static SplitResult splitBySize(String normalized) {
        List<String> paras = reflowParagraphs(normalized);
        SplitResult r = new SplitResult();
        r.mode = "size";
        if (paras.isEmpty()) {
            r.chapters.add(new Chapter("正文", normalized));
            r.totalChars = 1;
            return r;
        }
        int all = 0;
        for (String p : paras) all += countChars(p);
        if (all <= 3600) {
            r.chapters.add(new Chapter("正文", joinParas(paras)));
            r.totalChars = totalChars(r.chapters);
            return r;
        }
        final int target = 3200;
        List<Chapter> list = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int curChars = 0;
        int idx = 1;
        for (String p : paras) {
            int pc = countChars(p);
            if (curChars > 0 && curChars + pc > target + 600) {
                list.add(new Chapter("第" + idx + "节", cur.toString().trim()));
                idx++;
                cur.setLength(0);
                curChars = 0;
            }
            if (cur.length() > 0) cur.append("\n\n");
            cur.append(p);
            curChars += pc;
            if (curChars >= target) {
                list.add(new Chapter("第" + idx + "节", cur.toString().trim()));
                idx++;
                cur.setLength(0);
                curChars = 0;
            }
        }
        if (curChars > 0) list.add(new Chapter("第" + idx + "节", cur.toString().trim()));
        r.chapters = list;
        r.totalChars = totalChars(list);
        return r;
    }

    public static SplitResult splitText(String raw, String mode) {
        String normalized = normalizeText(raw);
        if (normalized.isEmpty()) {
            SplitResult r = new SplitResult();
            r.chapters.add(new Chapter("正文", ""));
            r.totalChars = 1;
            return r;
        }
        if ("size".equals(mode)) return splitBySize(normalized);
        return splitAuto(normalized, true);
    }

    private static List<String> reflowParagraphs(String normalized) {
        List<String> paras = new ArrayList<>();
        String[] lines = normalized.split("\n", -1);
        StringBuilder para = new StringBuilder();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) {
                if (para.length() > 0) {
                    paras.add(para.toString().trim());
                    para.setLength(0);
                }
                continue;
            }
            boolean continuation = false;
            if (para.length() > 0) {
                char last = para.charAt(para.length() - 1);
                continuation = TERMINAL.indexOf(last) < 0;
                if (line.length() < 20) continuation = false;
            }
            if (para.length() > 0) {
                if (continuation) {
                    char last = para.charAt(para.length() - 1);
                    char first = line.charAt(0);
                    boolean cjk = isCjk(last) || isCjk(first);
                    if (!cjk) para.append(' ');
                    para.append(line);
                } else {
                    paras.add(para.toString().trim());
                    para.setLength(0);
                    para.append(line);
                }
            } else {
                para.append(line);
            }
            if (line.length() < 20 || TERMINAL.indexOf(line.charAt(line.length() - 1)) >= 0) {
                paras.add(para.toString().trim());
                para.setLength(0);
            }
        }
        if (para.length() > 0) paras.add(para.toString().trim());
        return paras;
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF) || (c >= 0x3000 && c <= 0x303F) || (c >= 0xFF00 && c <= 0xFFEF);
    }

    private static String joinParas(List<String> paras) {
        StringBuilder sb = new StringBuilder();
        for (String p : paras) {
            if (p == null || p.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(p.trim());
        }
        return sb.toString();
    }

    /** 将若干原始行整理成段落文本（自动合并硬换行）。 */
    private static String buildContent(String[] lines, int from, int to, boolean reflow) {
        if (from >= to) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            String l = lines[i].trim();
            if (!l.isEmpty()) sb.append(l).append('\n');
        }
        String block = sb.toString();
        if (block.trim().isEmpty()) return "";
        if (!reflow) return normalizeText(block);
        return joinParas(reflowParagraphs(block));
    }

    public static int countChars(String s) {
        if (s == null) return 0;
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u3000') n++;
        }
        return n;
    }

    private static int totalChars(List<Chapter> chapters) {
        int n = 0;
        for (Chapter c : chapters) n += Math.max(1, countChars(c.content));
        return Math.max(1, n);
    }

    // ------------------------------------------------------------------ 标题/作者推断

    private static String stripExt(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(0, i) : name;
    }

    private static String[] guessTitleAuthor(String fileName) {
        String base = stripExt(fileName == null ? "" : fileName).trim();
        String title = "";
        String author = "";
        Matcher m = Pattern.compile("《([^》]{1,80})》").matcher(base);
        if (m.find()) title = m.group(1).trim();
        Matcher a = Pattern.compile("(?:作者|作\\s*者|by)\\s*[:：\\-—_ ]\\s*([^（(\\[【\\s]{1,30})", Pattern.CASE_INSENSITIVE).matcher(base);
        if (a.find()) author = a.group(1).trim();
        if (title.isEmpty()) {
            title = base.replaceAll("(?i)(作者|by)\\s*[:：].*$", "")
                    .replaceAll("[_]+", " ").replaceAll("\\s+", " ").trim();
            if (title.length() > 70) title = title.substring(0, 70).trim();
        }
        if (title.isEmpty()) title = "未命名书籍";
        return new String[]{title, author};
    }

    // ------------------------------------------------------------------ TXT / HTML

    public static Result parseTxt(byte[] data, String fileName) throws IOException {
        String text = normalizeText(decodeText(data));
        if (text.isEmpty()) throw new IOException("文件内容为空");
        String[] ta = guessTitleAuthor(fileName);
        Result r = new Result();
        r.format = "TXT";
        r.title = ta[0];
        r.author = ta[1];
        // 尝试从正文前 40 行提取“作者：xxx”
        if (r.author.isEmpty()) {
            String[] lines = text.split("\n");
            int lim = Math.min(lines.length, 40);
            for (int i = 0; i < lim; i++) {
                String l = lines[i].trim();
                if (l.length() > 40) continue;
                Matcher am = Pattern.compile("^作\\s*者\\s*[:：]\\s*(.{1,24})$").matcher(l);
                if (am.matches()) { r.author = am.group(1).trim(); break; }
            }
        }
        if (r.author.isEmpty()) r.author = "未知作者";
        SplitResult sr = splitText(text, "auto");
        r.chapters = sr.chapters;
        r.chapterMode = sr.mode;
        r.totalChars = sr.totalChars;
        return r;
    }

    public static Result parseHtml(byte[] data, String fileName) throws IOException {
        String html = decodeText(data);
        String title = firstMatch(html, "(?is)<title[^>]*>(.*?)</title>");
        if (title != null) title = cleanInlineText(title);
        String[] ta = guessTitleAuthor(fileName);
        String h1 = cleanInlineText(firstMatch(html, "(?is)<h1[^>]*>(.*?)</h1>"));
        if (title == null || title.isEmpty()) title = (h1 != null && !h1.isEmpty()) ? h1 : ta[0];
        if (title.length() > 80) title = ta[0];
        Result r = new Result();
        r.format = "HTML";
        r.title = title;
        r.author = ta[1].isEmpty() ? "未知作者" : ta[1];
        List<String> lines = htmlToLines(html);
        String raw = joinParas(lines);
        if (raw.isEmpty()) throw new IOException("HTML 中没有可读取的正文");
        SplitResult sr = splitAuto(raw, false);
        r.chapters = sr.chapters;
        r.chapterMode = "html";
        r.totalChars = sr.totalChars;
        return r;
    }

    private static String firstMatch(String s, String regex) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static String cleanInlineText(String html) {
        if (html == null) return "";
        String s = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("<[^>]+>", " ");
        s = decodeEntities(s);
        return s.replace('\u3000', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String decodeEntities(String s) {
        if (s == null || s.isEmpty()) return "";
        if (s.indexOf('&') < 0) return s;
        try {
            return Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString();
        } catch (Throwable t) {
            return s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        }
    }

    /** 将 HTML/XHTML 转成逐段文本行。 */
    public static List<String> htmlToLines(String html) {
        String s = html;
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?is)<head[^>]*>.*?</head>", " ");
        s = s.replaceAll("(?is)<(script|style|svg|noscript|template)[^>]*>.*?</\\1>", " ");
        Matcher body = Pattern.compile("(?is)<body[^>]*>(.*?)</body>").matcher(s);
        if (body.find()) s = body.group(1);
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</?(p|div|h[1-6]|li|ul|ol|blockquote|section|article|header|footer|aside|tr|table|pre|figure|figcaption|hr)(\\s[^>]*)?>", "\n");
        s = s.replaceAll("(?i)</?(td|th)(\\s[^>]*)?>", " ");
        s = s.replaceAll("<[^>]+>", "");
        s = decodeEntities(s);
        s = s.replace('\u00A0', ' ').replace('\u3000', ' ').replace('\r', '\n');
        List<String> lines = new ArrayList<>();
        for (String raw : s.split("\n", -1)) {
            String l = raw.replaceAll("[ \\t\\x0B\\f]+", " ").trim();
            if (!l.isEmpty()) lines.add(l);
        }
        return lines;
    }

    // ------------------------------------------------------------------ EPUB

    private static class ManifestItem {
        String id, href, mediaType, properties;
    }

    private static class OpfInfo {
        String title = "", author = "", coverId = "", tocId = "";
        String opfDir = "";
        LinkedHashMap<String, ManifestItem> items = new LinkedHashMap<>();
        List<String> spine = new ArrayList<>();
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
    }

    private static String readEntry(ZipFile zip, Map<String, ZipEntry> entries, String path) {
        if (path == null) return null;
        ZipEntry e = entries.get(normalizeZipPath(path));
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) {
            return readAll(in);
        } catch (Exception ex) {
            return null;
        }
    }

    private static byte[] readEntryBytes(ZipFile zip, Map<String, ZipEntry> entries, String path) {
        if (path == null) return null;
        ZipEntry e = entries.get(normalizeZipPath(path));
        if (e == null) return null;
        try (InputStream in = zip.getInputStream(e)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String normalizeZipPath(String p) {
        String s = p.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        while (s.startsWith("/")) s = s.substring(1);
        String[] parts = s.split("/");
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
            } else out.add(part);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    private static String resolveHref(String baseDir, String href) {
        if (href == null) return "";
        String h = href.trim();
        Matcher m = Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*):").matcher(h);
        if (m.find()) {
            String scheme = m.group(1).toLowerCase(Locale.ROOT);
            if (!scheme.equals("file")) return ""; // 忽略 http 等外部链接
            h = h.substring(h.indexOf(':') + 1);
        }
        int hash = h.indexOf('#');
        if (hash >= 0) h = h.substring(0, hash);
        int q = h.indexOf('?');
        if (q >= 0) h = h.substring(0, q);
        try {
            h = java.net.URLDecoder.decode(h.replace("+", "%2B"), "UTF-8");
        } catch (Exception ignored) { }
        if (h.startsWith("/")) return normalizeZipPath(h);
        return normalizeZipPath(baseDir.isEmpty() ? h : baseDir + "/" + h);
    }

    private static String readTagText(XmlPullParser p) throws Exception {
        StringBuilder sb = new StringBuilder();
        int depth = 1;
        while (depth > 0) {
            int ev = p.next();
            if (ev == XmlPullParser.START_TAG) depth++;
            else if (ev == XmlPullParser.END_TAG) depth--;
            else if (ev == XmlPullParser.TEXT && depth == 1) sb.append(p.getText());
        }
        return sb.toString();
    }

    private static OpfInfo parseOpf(String opf, String opfPath) throws Exception {
        OpfInfo info = new OpfInfo();
        int slash = opfPath.lastIndexOf('/');
        info.opfDir = slash >= 0 ? opfPath.substring(0, slash) : "";
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        p.setInput(new StringReader(opf));
        int ev = p.getEventType();
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = localName(p.getName());
                if (tag.equals("title")) {
                    if (info.title.isEmpty()) info.title = readTagText(p).trim();
                } else if (tag.equals("creator")) {
                    if (info.author.isEmpty()) info.author = readTagText(p).trim();
                } else if (tag.equals("meta")) {
                    String name = p.getAttributeValue(null, "name");
                    String content = p.getAttributeValue(null, "content");
                    if (name != null && content != null && (name.equalsIgnoreCase("cover") || name.toLowerCase(Locale.ROOT).endsWith(":cover"))) {
                        info.coverId = content;
                    }
                } else if (tag.equals("item")) {
                    ManifestItem it = new ManifestItem();
                    it.id = p.getAttributeValue(null, "id");
                    it.href = p.getAttributeValue(null, "href");
                    it.mediaType = p.getAttributeValue(null, "media-type");
                    it.properties = p.getAttributeValue(null, "properties");
                    if (it.id != null && it.href != null) info.items.put(it.id, it);
                } else if (tag.equals("spine")) {
                    String toc = p.getAttributeValue(null, "toc");
                    if (toc != null) info.tocId = toc;
                } else if (tag.equals("itemref")) {
                    String idref = p.getAttributeValue(null, "idref");
                    if (idref != null) info.spine.add(idref);
                }
            }
            ev = p.next();
        }
        return info;
    }

    private static Map<String, String> parseNcx(String ncx, String ncxPath) {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            int slash = ncxPath.lastIndexOf('/');
            String dir = slash >= 0 ? ncxPath.substring(0, slash) : "";
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new StringReader(ncx));
            String label = null;
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String tag = localName(p.getName());
                    if (tag.equals("navLabel")) {
                        label = readTagText(p).replaceAll("\\s+", " ").trim();
                    } else if (tag.equals("content")) {
                        String src = p.getAttributeValue(null, "src");
                        if (src != null) {
                            String path = resolveHref(dir, src);
                            if (!path.isEmpty() && label != null && !label.isEmpty()) {
                                if (!map.containsKey(path)) map.put(path, label);
                            }
                        }
                    }
                }
                ev = p.next();
            }
        } catch (Exception ignored) { }
        return map;
    }

    private static Map<String, String> parseNav(String navHtml, String navPath) {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            int slash = navPath.lastIndexOf('/');
            String dir = slash >= 0 ? navPath.substring(0, slash) : "";
            Matcher m = Pattern.compile("(?is)<a[^>]+href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>").matcher(navHtml);
            while (m.find()) {
                String path = resolveHref(dir, m.group(1));
                String label = cleanInlineText(m.group(2));
                if (!path.isEmpty() && !label.isEmpty() && !map.containsKey(path)) map.put(path, label);
            }
        } catch (Exception ignored) { }
        return map;
    }

    private static String firstHeadingText(String html) {
        Matcher m = Pattern.compile("(?is)<h([1-3])[^>]*>(.*?)</h\\1>").matcher(html);
        while (m.find()) {
            String t = cleanInlineText(m.group(2));
            if (!t.isEmpty() && t.length() <= 46) return t;
        }
        return null;
    }

    private static String makeCoverDataUrl(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return "";
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return "";
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 640) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp == null) return "";
            int maxW = 420, maxH = 640;
            float scale = Math.min(maxW / (float) bmp.getWidth(), maxH / (float) bmp.getHeight());
            if (scale > 1f) scale = 1f;
            int w = Math.max(1, Math.round(bmp.getWidth() * scale));
            int h = Math.max(1, Math.round(bmp.getHeight() * scale));
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            canvas.drawColor(Color.rgb(246, 241, 231));
            canvas.drawBitmap(bmp, null, new android.graphics.Rect(0, 0, w, h), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, 84, bos);
            if (bmp != out) out.recycle();
            bmp.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String coverAccent(byte[] bytes) {
        if (bytes == null) return "";
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 16;
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bmp == null) return "";
            long r = 0, g = 0, b = 0, n = 0;
            int w = bmp.getWidth(), h = bmp.getHeight();
            for (int y = 0; y < h; y += Math.max(1, h / 16)) {
                for (int x = 0; x < w; x += Math.max(1, w / 16)) {
                    int c = bmp.getPixel(x, y);
                    r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++;
                }
            }
            bmp.recycle();
            if (n == 0) return "";
            int rr = (int) (r / n), gg = (int) (g / n), bb = (int) (b / n);
            // 稍微提亮并提高饱和度，避免过暗
            float[] hsv = new float[3];
            Color.RGBToHSV(rr, gg, bb, hsv);
            hsv[1] = Math.min(1f, hsv[1] * 1.15f + 0.08f);
            hsv[2] = Math.max(0.32f, Math.min(0.72f, hsv[2]));
            return String.format(Locale.ROOT, "#%06X", (Color.HSVToColor(hsv) & 0xFFFFFF));
        } catch (Throwable t) {
            return "";
        }
    }

    private static ZipFile openZipFile(File file) throws IOException {
        try {
            return new ZipFile(file);
        } catch (Exception ze) {
            throw new IOException("EPUB 文件损坏，或不是有效的 EPUB 电子书");
        }
    }

    public static Result parseEpub(File file, String fileName) throws IOException {
        Result r = new Result();
        r.format = "EPUB";
        String[] ta = guessTitleAuthor(fileName);
        r.title = ta[0];
        r.author = "未知作者";
        try (ZipFile zip = openZipFile(file)) {
            Map<String, ZipEntry> entries = new HashMap<>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                entries.put(normalizeZipPath(e.getName()), e);
            }
            String container = readEntry(zip, entries, "META-INF/container.xml");
            String opfPath = null;
            if (container != null) {
                Matcher m = Pattern.compile("(?is)<rootfile[^>]*\\bfull-path\\s*=\\s*[\"']([^\"']+)[\"']").matcher(container);
                if (m.find()) opfPath = normalizeZipPath(m.group(1));
            }
            if (opfPath == null || !entries.containsKey(opfPath)) {
                for (String k : entries.keySet()) {
                    if (k.toLowerCase(Locale.ROOT).endsWith(".opf")) { opfPath = k; break; }
                }
            }
            if (opfPath == null) throw new IOException("EPUB 缺少 OPF 文件，无法解析");
            String opf = readEntry(zip, entries, opfPath);
            if (opf == null) throw new IOException("EPUB 的 OPF 文件无法读取");
            OpfInfo info = parseOpf(opf, opfPath);
            if (info.title != null && !info.title.isEmpty()) r.title = info.title;
            if (info.author != null && !info.author.isEmpty()) r.author = info.author;

            // 目录标题：优先 NCX，其次 EPUB3 nav
            Map<String, String> tocTitles = new LinkedHashMap<>();
            ManifestItem ncxItem = info.tocId.isEmpty() ? null : info.items.get(info.tocId);
            if (ncxItem == null) {
                for (ManifestItem it : info.items.values()) {
                    if (it.mediaType != null && it.mediaType.toLowerCase(Locale.ROOT).contains("dtbncx")) { ncxItem = it; break; }
                    if (it.href != null && it.href.toLowerCase(Locale.ROOT).endsWith(".ncx")) { ncxItem = it; break; }
                }
            }
            if (ncxItem != null) {
                String ncxPath = resolveHref(info.opfDir, ncxItem.href);
                String ncx = readEntry(zip, entries, ncxPath);
                if (ncx != null) tocTitles.putAll(parseNcx(ncx, ncxPath));
            }
            if (tocTitles.isEmpty()) {
                for (ManifestItem it : info.items.values()) {
                    if (it.properties != null && it.properties.matches("(?i).*\\bnav\\b.*")) {
                        String navPath = resolveHref(info.opfDir, it.href);
                        String nav = readEntry(zip, entries, navPath);
                        if (nav != null) tocTitles.putAll(parseNav(nav, navPath));
                        break;
                    }
                }
            }

            // 封面
            LinearCover cover = findCover(zip, entries, info);
            if (cover != null) {
                r.coverDataUrl = makeCoverDataUrl(cover.bytes);
                r.accentColor = coverAccent(cover.bytes);
            }

            // 正文（按 spine 顺序）
            List<Chapter> chapters = new ArrayList<>();
            int spineIndex = 0;
            for (String idref : info.spine) {
                ManifestItem item = info.items.get(idref);
                if (item == null || item.href == null) continue;
                String mt = item.mediaType == null ? "" : item.mediaType.toLowerCase(Locale.ROOT);
                if (mt.startsWith("image/") || mt.startsWith("audio/") || mt.startsWith("video/")) continue;
                if (!(mt.contains("html") || mt.contains("xml") || item.href.toLowerCase(Locale.ROOT).matches(".*\\.(x?html?|xml)$"))) continue;
                String path = resolveHref(info.opfDir, item.href);
                ZipEntry ze = entries.get(path);
                if (ze == null) {
                    // 某些 EPUB 的 href 编码与条目名不一致，做一次宽松匹配
                    for (Map.Entry<String, ZipEntry> e : entries.entrySet()) {
                        if (e.getKey().equalsIgnoreCase(path)) { ze = e.getValue(); path = e.getKey(); break; }
                    }
                }
                if (ze == null) continue;
                byte[] rawBytes;
                try (InputStream in = zip.getInputStream(ze)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    rawBytes = bos.toByteArray();
                }
                String html;
                String htmlStr = new String(rawBytes, StandardCharsets.UTF_8);
                if (htmlStr.contains("\uFFFD")) {
                    try { html = decodeText(rawBytes); } catch (Exception ex) { html = htmlStr; }
                } else html = htmlStr;
                String firstH = firstHeadingText(html);
                List<String> lines = htmlToLines(html);
                if (lines.isEmpty()) continue;
                String tocTitle = tocTitles.get(path);
                String title = chooseEpubTitle(firstH, tocTitle, r.title, lines, ++spineIndex);
                // 去掉正文开头重复的标题行
                while (!lines.isEmpty()) {
                    String norm = normalizeHeadingLine(lines.get(0));
                    if (norm.equals(title) || (firstH != null && norm.equals(normalizeHeadingLine(firstH)))
                            || norm.equals(normalizeHeadingLine(r.title)) || (tocTitle != null && norm.equals(normalizeHeadingLine(tocTitle)))) {
                        lines.remove(0);
                    } else break;
                }
                if (lines.isEmpty()) continue;
                String joined = joinParas(lines);
                SplitResult multi = splitAuto(joined, false);
                if (multi.chapters.size() >= 2) {
                    chapters.addAll(multi.chapters);
                } else {
                    String content = joinParas(reflowParagraphs(joined));
                    if (!content.isEmpty()) chapters.add(new Chapter(title, content));
                }
            }
            if (chapters.isEmpty()) {
                // 没有可用 spine 时，尝试扫描所有 xhtml/html 文件
                for (Map.Entry<String, ZipEntry> e : entries.entrySet()) {
                    String lower = e.getKey().toLowerCase(Locale.ROOT);
                    if (!(lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm"))) continue;
                    String html = readEntry(zip, entries, e.getKey());
                    if (html == null) continue;
                    List<String> lines = htmlToLines(html);
                    if (lines.isEmpty()) continue;
                    String title = chooseEpubTitle(firstHeadingText(html), tocTitles.get(e.getKey()), r.title, lines, chapters.size() + 1);
                    while (!lines.isEmpty() && normalizeHeadingLine(lines.get(0)).equals(title)) lines.remove(0);
                    if (!lines.isEmpty()) chapters.add(new Chapter(title, joinParas(reflowParagraphs(joinParas(lines)))));
                }
            }
            if (chapters.isEmpty()) throw new IOException("EPUB 中没有可读取的正文");
            r.chapters = chapters;
            r.chapterMode = "epub";
            r.totalChars = totalChars(chapters);
            return r;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("EPUB 解析失败：" + e.getMessage(), e);
        }
    }

    private static class LinearCover {
        byte[] bytes;
    }

    private static LinearCover findCover(ZipFile zip, Map<String, ZipEntry> entries, OpfInfo info) {
        ManifestItem cand = null;
        for (ManifestItem it : info.items.values()) {
            if (it.properties != null && it.properties.toLowerCase(Locale.ROOT).contains("cover-image")
                    && it.mediaType != null && it.mediaType.startsWith("image/")) { cand = it; break; }
        }
        if (cand == null && !info.coverId.isEmpty()) {
            ManifestItem it = info.items.get(info.coverId);
            if (it != null && it.mediaType != null && it.mediaType.startsWith("image/")) cand = it;
        }
        if (cand == null) {
            for (ManifestItem it : info.items.values()) {
                if (it.mediaType != null && it.mediaType.startsWith("image/")
                        && ((it.id != null && it.id.toLowerCase(Locale.ROOT).contains("cover"))
                        || (it.href != null && it.href.toLowerCase(Locale.ROOT).contains("cover")))) { cand = it; break; }
            }
        }
        if (cand == null) {
            for (ManifestItem it : info.items.values()) {
                if (it.mediaType != null && it.mediaType.startsWith("image/")) { cand = it; break; }
            }
        }
        if (cand == null) return null;
        byte[] b = readEntryBytes(zip, entries, resolveHref(info.opfDir, cand.href));
        if (b == null) return null;
        LinearCover c = new LinearCover();
        c.bytes = b;
        return c;
    }

    private static String chooseEpubTitle(String firstHeading, String tocTitle, String bookTitle, List<String> lines, int index) {
        String fh = firstHeading == null ? "" : firstHeading.trim();
        String tt = tocTitle == null ? "" : tocTitle.trim();
        String bt = bookTitle == null ? "" : bookTitle.trim();
        boolean fhIsBookTitle = !fh.isEmpty() && fh.equals(bt);
        String nb = normalizeHeadingLine(bt);
        if (!fh.isEmpty() && !fhIsBookTitle) {
            if (tt.isEmpty()) return fh;
            String nf = normalizeHeadingLine(fh), nt = normalizeHeadingLine(tt);
            if (nf.equals(nt) || nf.startsWith(nt) || nt.startsWith(nf)) return fh;
            return tt;
        }
        if (!tt.isEmpty() && !normalizeHeadingLine(tt).equals(nb)) return tt;
        if (!lines.isEmpty()) {
            String l0 = lines.get(0).trim();
            if (l0.length() <= 32 && headingTitle(l0) == null && !l0.equals(bt) && TERMINAL.indexOf(l0.charAt(l0.length() - 1)) < 0) {
                String norm = normalizeHeadingLine(l0);
                if (norm.equals(nb) || norm.equals(normalizeHeadingLine(tt))) return "第" + index + "章";
                return l0;
            }
        }
        return "第" + index + "章";
    }

    // ------------------------------------------------------------------ 统一入口

    public static Result parseFile(File file, String fileName) throws IOException {
        if (file == null || !file.exists() || file.length() == 0) throw new IOException("文件为空或不存在");
        if (file.length() > 80L * 1024 * 1024) throw new IOException("文件过大（超过 80MB）");
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        byte[] data = readFileBytes(file);
        boolean zipMagic = data.length > 4 && data[0] == 'P' && data[1] == 'K' && (data[2] == 3 || data[2] == 5 || data[2] == 7);
        if (lower.endsWith(".epub") || (zipMagic && lower.endsWith(".zip"))) {
            return parseEpub(file, fileName);
        }
        if (zipMagic && !lower.endsWith(".txt")) {
            // 有些文件管理器不保留扩展名，按 EPUB 尝试
            try { return parseEpub(file, fileName); } catch (Exception ignored) { }
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml")) {
            return parseHtml(data, fileName);
        }
        if (lower.endsWith(".txt") || lower.endsWith(".text") || lower.endsWith(".md") || lower.endsWith(".mdown") || lower.isEmpty()) {
            return parseTxt(data, fileName);
        }
        // 未知扩展名：尝试当作文本读取
        try {
            return parseTxt(data, fileName);
        } catch (IOException e) {
            throw new IOException("暂不支持该格式，请选择 TXT 或 EPUB 文件");
        }
    }

    public static Result parseBytes(byte[] data, String fileName) throws IOException {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".epub")) {
            throw new IOException("示例 EPUB 解析请使用 parseFile");
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml")) return parseHtml(data, fileName);
        return parseTxt(data, fileName);
    }

    private static byte[] readFileBytes(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            long len = file.length();
            if (len > 80L * 1024 * 1024) throw new IOException("文件过大");
            ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(len, 8 * 1024 * 1024));
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}
