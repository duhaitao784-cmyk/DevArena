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

    @Update("UPDATE conversation SET title = #{title}, updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    void rename(long id, String title);

    // 模型回答期间也可能有人改名。保存问答时只补空标题，绝不回写旧的提取进度。
    @Update("""
            UPDATE conversation SET title = COALESCE(title, #{firstTitle}), updated_at = CURRENT_TIMESTAMP(3)
            WHERE id = #{id}
            """)
    void touch(long id, String firstTitle);

    // 比较原进度，防止两个后端重复提交同一批结果。提取操作不改变会话列表排序。
    @Update("""
            UPDATE conversation SET extracted_through = #{through}, updated_at = updated_at
            WHERE id = #{id} AND extracted_through = #{previous}
            """)
    int advanceExtraction(long id, long previous, long through);

    @Select("SELECT EXISTS(SELECT 1 FROM message WHERE conversation_id = #{id} AND sequence_no > #{through})")
    boolean hasMessagesAfter(long id, long through);
}
