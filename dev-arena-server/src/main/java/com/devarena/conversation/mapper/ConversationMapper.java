package com.devarena.conversation.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.conversation.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {

    @Select("SELECT * FROM conversation WHERE session_id = #{sessionId}")
    Conversation findBySessionId(String sessionId);

    @Select("""
            SELECT * FROM conversation WHERE project_id = #{projectId}
            ORDER BY updated_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<Conversation> listRecent(long projectId, int offset, int limit);

    @Update("UPDATE conversation SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    void touch(long id);
}
