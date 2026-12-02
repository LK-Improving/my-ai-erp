package com.ainativeerp.service.chat;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.ainativeerp.model.tool.ToolIdentity;

/**
 * 聊天编排出口。实现负责把只读工具交给模型，执行工具调用并返回最终回答。
 * 业务服务只依赖该接口，测试可替换为假实现。
 */
public interface ChatAssistant {

    String answer(ToolIdentity identity, List<ChatTurn> history, String userInput);

    /**
     * 先静默完成只读工具轮次，再把最终回答按 token 交给 {@code onToken}。
     * 某一轮在确认没有工具调用之前，正文只暂存，不推给客户端。
     * {@code cancelled} 为 true，或 {@code onToken} 抛出 {@link ChatStreamCancelled} 时立即停止，
     * 不再向模型要后续 token，也不再执行只读工具。
     */
    default void streamAnswer(
            ToolIdentity identity, List<ChatTurn> history, String userInput, Consumer<String> onToken) {
        streamAnswer(identity, history, userInput, onToken, () -> false);
    }

    void streamAnswer(
            ToolIdentity identity,
            List<ChatTurn> history,
            String userInput,
            Consumer<String> onToken,
            BooleanSupplier cancelled);
}
