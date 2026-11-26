/** 调用方提交给 `/api/chat/stream` 的消息体，字段与旧前端请求保持一致。 */
export type ChatStreamRequest = {
  message: string;
  conversationId: string;
  userId?: string;
  tenantId?: string;
};

/** 审批语义中前端可见的状态；执行结果与审批结论分开，不能用流文本推断「已执行」。 */
export type ApprovalDecision = 'pending' | 'approved' | 'rejected';

export type ApprovalExecution = 'unknown' | 'running' | 'succeeded' | 'failed';

export type ApprovalSummary = {
  id: string;
  decision: ApprovalDecision;
  execution: ApprovalExecution;
  /** 回执未确认时界面应提示，不得自动再次提交。 */
  receiptUnconfirmed?: boolean;
};
