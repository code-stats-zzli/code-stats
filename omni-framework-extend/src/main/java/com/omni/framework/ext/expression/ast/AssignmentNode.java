package com.omni.framework.ext.expression.ast;

import com.omni.framework.ext.expression.EvaluationContext;
import com.omni.framework.ext.expression.evaluator.Evaluator;

public class AssignmentNode extends ExpressionNode {
    private final VariableNode variable;
    private final ExpressionNode value;

    public AssignmentNode(VariableNode variable, ExpressionNode value) {
        this.variable = variable;
        this.value = value;
    }

    public VariableNode getVariable() {
        return variable;
    }

    public ExpressionNode getValue() {
        return value;
    }

    @Override
    public Object accept(Evaluator visitor, EvaluationContext context) {
        return visitor.visitAssignment(this, context);
    }
}