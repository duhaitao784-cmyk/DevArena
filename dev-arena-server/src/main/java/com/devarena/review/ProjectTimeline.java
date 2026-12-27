package com.devarena.review;

import java.util.regex.Pattern;

import com.devarena.common.exception.ApiException;
import com.devarena.project.service.ProjectService;
import com.devarena.review.ProjectEvent.Page;
import com.devarena.review.ProjectEvent.Type;
import com.devarena.review.ProjectEventMapper.Anchor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class ProjectTimeline {

    private static final Pattern EVENT_ID = Pattern.compile("([A-Z_]{1,32})-([1-9][0-9]{0,18})");
    private final ProjectService projects;
    private final ProjectEventMapper events;

    public ProjectTimeline(ProjectService projects, ProjectEventMapper events) {
        this.projects = projects;
        this.events = events;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page page(long projectId, Type type, String after, int limit) {
        projects.get(projectId);
        var anchor = after == null ? null : anchor(projectId, type, after);
        var rows = events.page(projectId, type, anchor, limit + 1);
        var page = rows.stream().limit(limit).map(row -> ProjectEvent.from(projectId, row)).toList();
        return new Page(projectId, page, rows.size() > limit ? page.getLast().eventId() : null);
    }

    private Anchor anchor(long projectId, Type filter, String after) {
        var match = EVENT_ID.matcher(after);
        if (!match.matches()) {
            throw ApiException.invalid("after 请使用上一页返回的 nextAfter");
        }
        Type type;
        long id;
        try {
            type = Type.valueOf(match.group(1));
            id = Long.parseLong(match.group(2));
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalid("事件类型或编号不正确");
        }
        if (filter != null && type != filter) {
            throw ApiException.invalid("切换事件类型时请从第一页开始");
        }
        var anchor = events.anchor(projectId, type, id);
        if (anchor == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROJECT_EVENT_NOT_FOUND", "当前项目中没有这条事件");
        }
        return anchor;
    }
}
