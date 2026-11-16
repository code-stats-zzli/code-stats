package com.omni.framework.extend.expression.ast;

import com.omni.framework.extend.expression.EvaluationContext;
import com.omni.framework.extend.expression.evaluator.Evaluator;

public abstract class ExpressionNode {
    public abstract Object accept(Evaluator visitor, EvaluationContext context);
}