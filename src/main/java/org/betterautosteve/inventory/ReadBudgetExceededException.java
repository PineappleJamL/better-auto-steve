package org.betterautosteve.inventory;

/** 只标记读取合作预算耗尽；不代表权限失败，也不授权重试任何实际搬运。 */
public class ReadBudgetExceededException extends ReflectiveOperationException {
    private static final long serialVersionUID=1L;
    public ReadBudgetExceededException(String message){super(message);}
}
