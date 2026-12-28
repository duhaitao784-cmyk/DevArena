package com.devarena.conversation.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.conversation.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    @Select("SELECT content FROM message WHERE project_id = #{projectId} AND id = #{id} AND role = 'ASSISTANT'")
    String answer(long projectId, long id);

    @Select("""
            SELECT * FROM message WHERE conversation_id = #{conversationId} AND sequence_no > #{after}
            ORDER BY sequence_no LIMIT #{limit}
            """)
    List<ChatMessage> listAfter(long conversationId, long after, int limit);

    @Select("""
            SELECT * FROM message WHERE conversation_id = #{conversationId}
            ORDER BY sequence_no DESC LIMIT #{limit}
            """)
    List<ChatMessage> latest(long conversationId, int limit);

    @Select("""
            SELECT * FROM message WHERE conversation_id = #{conversationId} AND sequence_no < #{before}
            ORDER BY sequence_no DESC LIMIT #{limit}
            """)
    List<ChatMessage> listBefore(long conversationId, long before, int limit);
}
