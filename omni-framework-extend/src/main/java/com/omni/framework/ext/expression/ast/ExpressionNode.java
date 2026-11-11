package com.omni.framework.ext.expression.ast;

import com.omni.framework.ext.expression.EvaluationContext;
import com.omni.framework.ext.expression.evaluator.Evaluator;

public abstract class ExpressionNode {
    public abstract Object accept(Evaluator visitor, EvaluationContext context);
}