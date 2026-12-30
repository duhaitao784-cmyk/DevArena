package com.devarena.agent.requirement;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.devarena.execution.model.AgentActivity;
import com.devarena.requirement.entity.Requirement.Kind;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.requirement.model.RequirementCandidate;

/** 离线演示只截取采访中实际出现的语句，不从场景配置补齐答案。 */
public class DemoRequirementExtractor implements RequirementExtractor {

    private static final List<Example> EXAMPLES = List.of(
            new Example("线上自习室预约", Kind.FEATURE, "想把手写的预约登记本换成线上预约系统。"),
            new Example("选择预约时间和座位", Kind.FEATURE, "我希望顾客能自己选时间和座位。"),
            new Example("门店营业时间", Kind.FACT, "按门店当地时间，[^。]*开门，[^。]*关门。"),
            new Example("可提前预约的日期范围", Kind.CONSTRAINT,
                    "按门店当地日期计算，[^。]*都可以预约，含首尾两天。(?:开始时间正好是现在可以订，已经过去的时段不能订。)?"),
            new Example("取消预约的提前通知时间", Kind.PREFERENCE, "我倾向于让顾客[^。]*取消[^。]*。具体时长能商量。"),
            new Example("首版预算意向", Kind.PREFERENCE, "首版希望把费用控制在[^。]*。"),
            new Example("首版试用时间", Kind.PREFERENCE, "最好在[^。]*试用[^。]*。"),
            new Example("核对自提订单", Kind.CONSTRAINT, "两单饮品就算品名一样，[^。]*。"),
            new Example("每杯单独设置口味", Kind.FEATURE, "每杯饮品单独记录[^。]*。"),
            new Example("取餐等待时间", Kind.PREFERENCE, "平时希望顾客[^。]*拿到饮品[^。]*。"));

    @Override
    public List<RequirementCandidate> extract(List<InterviewTurn> turns, AgentActivity activity) {
        var results = new ArrayList<RequirementCandidate>();
        for (var turn : turns) {
            for (var example : EXAMPLES) {
                var matcher = example.pattern().matcher(turn.answer());
                if (matcher.find()) {
                    String quote = matcher.group();
                    results.add(new RequirementCandidate(turn.sourceMessageId(), quote,
                            example.kind(), example.title(), quote));
                }
            }
        }
        return results;
    }

    private record Example(String title, Kind kind, Pattern pattern) {
        Example(String title, Kind kind, String pattern) {
            this(title, kind, Pattern.compile(pattern));
        }
    }
}
