package com.devarena.project.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.UpdatableEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("project")
public class Project extends UpdatableEntity {

    private String name;
    private String scenarioId;
    private Integer scenarioRevision;
    private Status status;

    public enum Status { ACTIVE, ARCHIVED }
}
