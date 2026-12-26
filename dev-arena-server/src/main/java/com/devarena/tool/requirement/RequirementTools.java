package com.devarena.tool.requirement;

import java.util.List;
import java.util.Set;

import com.devarena.agent.core.AgentRole;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.requirement.mapper.RequirementLookupMapper;
import com.devarena.requirement.model.RequirementSource;
import com.devarena.tool.core.ToolRegistry;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** ToolContext 由服务端设置，不会出现在模型的参数定义里。 */
@Component
@Profile("mysql")
public class RequirementTools implements ToolRegistry.ToolSet {

    public static final String PROJECT_ID = "projectId";
    public static final String SEARCH = "searchRequirements";
    public static final String CONFIRMED = "listConfirmedRequirements";
    public static final String HISTORY = "getRequirementHistory";
    private static final int PAGE_SIZE = 5;
    private static final String KEYWORD = "标题或描述中的连续原文，最多 50 个字符。省略时不筛选";
    private static final String OFFSET = "跳过的条数，默认 0。每页 5 条，有下一页时加 5，最大 1000";

    private final RequirementLookupMapper lookup;

    public RequirementTools(RequirementLookupMapper lookup) {
        this.lookup = lookup;
    }

    @Override
    public AgentRole<?> role() {
        return RequirementAnalystAgent.ROLE;
    }

    @Tool(name = SEARCH, description = "查询本项目的当前需求，包含草稿、已确认和已驳回的需求，按编号倒序")
    public Page searchRequirements(@ToolParam(description = KEYWORD, required = false) String keyword,
                                   @ToolParam(description = OFFSET, required = false) Integer offset,
                                   ToolContext context) {
        return search(context, keyword, offset, false);
    }

    @Tool(name = CONFIRMED, description = "只查询本项目当前生效的已确认需求，按编号倒序")
    public Page listConfirmedRequirements(@ToolParam(description = KEYWORD, required = false) String keyword,
                                          @ToolParam(description = OFFSET, required = false) Integer offset,
                                          ToolContext context) {
        return search(context, keyword, offset, true);
    }

    @Tool(name = HISTORY, description = "按需求编号读取本项目中的版本历史，按版本倒序，历史状态不代表当前状态")
    public Page getRequirementHistory(@ToolParam(description = "需求的正整数编号") long requirementId,
                                      @ToolParam(description = OFFSET, required = false) Integer offset,
                                      ToolContext context) {
        return page(lookup.history(project(context), requirementId, PAGE_SIZE + 1, offset == null ? 0 : offset));
    }

    private Page search(ToolContext context, String keyword, Integer offset, boolean confirmedOnly) {
        return page(lookup.search(project(context), keyword == null ? "" : keyword.strip(), confirmedOnly,
                PAGE_SIZE + 1, offset == null ? 0 : offset));
    }

    private long project(ToolContext context) {
        return (Long) context.getContext().get(PROJECT_ID);
    }

    private Page page(List<RequirementSource> rows) {
        return new Page(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    public record Page(List<RequirementSource> results, boolean hasMore) {
    }

    /** 在方法绑定前校验原始参数，禁止额外字段和字符串、浮点数到 ID 的隐式转换。 */
    public static boolean accepts(String tool, JsonNode input) {
        if (!input.isObject()) {
            return false;
        }
        var offset = input.get("offset");
        if (offset != null && (!offset.isIntegralNumber() || !offset.canConvertToInt()
                || offset.asInt() < 0 || offset.asInt() > 1000)) {
            return false;
        }
        if (HISTORY.equals(tool)) {
            var id = input.path("requirementId");
            return Set.of("requirementId", "offset").containsAll(input.propertyNames())
                    && id.isIntegralNumber() && id.canConvertToLong() && id.asLong() > 0;
        }
        var keyword = input.get("keyword");
        return (SEARCH.equals(tool) || CONFIRMED.equals(tool))
                && Set.of("keyword", "offset").containsAll(input.propertyNames())
                && (keyword == null || keyword.isString() && keyword.asString().length() <= 50);
    }
}
