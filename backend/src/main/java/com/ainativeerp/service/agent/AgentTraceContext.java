package com.ainativeerp.service.agent;

import com.ainativeerp.model.agent.AgentTrace;

/**
 * 线程内活跃追踪上下文，供聊天编排把当前 AgentTrace 透明传给 ToolExecutionRuntime，
 * 不改动 ChatAssistant 接口签名。使用 try-with-resources 确保退出时恢复现场。
 */
public final class AgentTraceContext {

    private static final ThreadLocal<ActiveTrace> CURRENT = new ThreadLocal<>();

    private AgentTraceContext() {
    }

    public static Scope open(AgentTrace trace, String agentName) {
        ActiveTrace previous = CURRENT.get();
        if (trace == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(new ActiveTrace(trace, agentName));
        }
        return new Scope(previous);
    }

    public static ActiveTrace current() {
        return CURRENT.get();
    }

    public record ActiveTrace(AgentTrace trace, String agentName) {
    }

    public static final class Scope implements AutoCloseable {

        private final ActiveTrace previous;
        private boolean closed;

        private Scope(ActiveTrace previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
