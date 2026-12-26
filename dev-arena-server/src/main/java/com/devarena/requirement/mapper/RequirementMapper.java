package com.devarena.requirement.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.requirement.entity.Requirement;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface RequirementMapper extends BaseMapper<Requirement> {
}
