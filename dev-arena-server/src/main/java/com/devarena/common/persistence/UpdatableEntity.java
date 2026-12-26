package com.devarena.common.persistence;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Getter;

/** 只用于有更新时间的项目、会话和需求，避免更新时写回旧时间。 */
@Getter
public abstract class UpdatableEntity extends BaseEntity {

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime updatedAt;
}
