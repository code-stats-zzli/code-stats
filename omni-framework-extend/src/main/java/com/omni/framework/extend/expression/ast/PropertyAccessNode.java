package com.omni.framework.extend.expression.ast;

import com.omni.framework.extend.expression.EvaluationContext;
import com.omni.framework.extend.expression.evaluator.Evaluator;

public class PropertyAccessNode extends ExpressionNode {
    private final ExpressionNode target;
    private final String property;

    public PropertyAccessNode(ExpressionNode target, String property) {
        this.target = target;
        this.property = property;
    }

    public ExpressionNode getTarget() {
        return target;
    }

    public String getProperty() {
        return property;
    }

    @Override
    public Object accept(Evaluator visitor, EvaluationContext context) {
        return visitor.visitPropertyAccess(this, context);
    }
}