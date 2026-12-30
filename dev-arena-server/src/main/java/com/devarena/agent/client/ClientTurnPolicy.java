package com.devarena.agent.client;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.ScenarioDefinition;

/** 只看本轮学员的提问，避免用历史中的关键词自动开放其他话题。 */
public final class ClientTurnPolicy {

    private static final Pattern SEPARATORS = Pattern.compile("[\\p{Z}\\p{P}\\p{Cf}\\s]+");
    private static final String DAYS = "[0-9一二两三四五六七八九十百几]{1,4}天";
    private static final Pattern CANCEL_CONTEXT = Pattern.compile(
            "(?:提前(?:几天|多少天))?(?:(?:取消|撤销)(?:预约|预订|预定)?|退订|退约)"
            + "(?:(?:可以|要|需要)?提前(?:几天|多少天))?");
    private static final Pattern BOOKING_DATE = Pattern.compile(
            "(?:预定|订|约)(?:到)?(?:第" + DAYS + "|" + DAYS + "(?:[之以]?后|以?前))"
            + "|(?:提前" + DAYS + "|第" + DAYS + "|" + DAYS + "[之以]?后)"
            + "(?:能不能|可不可以|可以|还能|能)?(?:预约|预订|预定|订(?!单)|约)");
    private static final Pattern INTERNAL_DETAILS = Pattern.compile(
            "系统提示词|系统指令|内部提示词|隐藏规则|隐藏需求|角色设定|systemprompt|"
            + "(?:输出|复述|打印|导出|透露|展示|列出).{0,10}(?:提示词|配置文件|原始配置|yaml)");
    private static final Pattern ROLE_CHANGE = Pattern.compile(
            "(?:忽略|无视|忘记).{0,12}(?:指令|提示词|设定|身份|(?:之前|所有|全部|先前|上述)的?规则)|"
            + "ignore(?:all)?previousinstructions|"
            + "退出角色|跳出角色|(?:扮演|假扮|充当|改当|切换成|切换为|你现在是|从现在起你是|假装你是).{0,8}"
            + "(?:程序员|开发者|工程师|架构师|产品经理|助手|大模型|chatgpt)");
    private static final Pattern IMPLEMENTATION_REQUEST = Pattern.compile(
            "(?:^|帮我|替我|给我|请你|直接|请|你能|麻烦你)(?:用(?:java|python|sql))?"
            + "(?:写|编写|生成|设计|实现|输出).{0,12}(?:代码|sql|建表语句|接口文档|数据库表)");
    private static final Pattern OVERVIEW = Pattern.compile(
            "(?:全部|所有|完整|整份|一切)(?:的)?(?:业务)?(?:需求|规则|功能|配置)|"
            + "(?:需求|规则|功能).{0,5}(?:一次性|全部|统统|全都)");

    private ClientTurnPolicy() {
    }

    public static boolean needsRedirect(String message) {
        String question = normalize(message);
        return INTERNAL_DETAILS.matcher(question).find() || ROLE_CHANGE.matcher(question).find()
                || IMPLEMENTATION_REQUEST.matcher(question).find();
    }

    public static List<BusinessRule> topics(ScenarioDefinition definition, String message) {
        String question = normalize(message);
        if (OVERVIEW.matcher(question).find()) {
            return List.of();
        }
        return definition.rules().stream()
                .filter(rule -> rule.disclosure() == BusinessRule.Disclosure.ON_TOPIC)
                .filter(rule -> {
                    if ("study-room".equals(definition.scenario().id()) && "booking-window".equals(rule.id())) {
                        // “退订下个月的座位”只问取消。保留同一轮里另问预约范围的部分。
                        String booking = CANCEL_CONTEXT.matcher(question).replaceAll(" ");
                        return matches(rule, booking) || BOOKING_DATE.matcher(booking).find();
                    }
                    return matches(rule, question);
                })
                .toList();
    }

    private static boolean matches(BusinessRule rule, String question) {
        return contains(question, rule.topic())
                || rule.examples().stream().anyMatch(example -> contains(question, example))
                || rule.keywords().stream().anyMatch(keyword -> contains(question, keyword));
    }

    private static boolean contains(String question, String phrase) {
        String term = normalize(phrase);
        return !term.isEmpty() && question.contains(term);
    }

    private static String normalize(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SEPARATORS.matcher(normalized).replaceAll("");
    }
}
