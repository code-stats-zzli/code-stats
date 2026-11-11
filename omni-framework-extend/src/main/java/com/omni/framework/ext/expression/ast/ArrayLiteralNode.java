package com.omni.framework.ext.expression.ast;

import com.omni.framework.ext.expression.EvaluationContext;
import com.omni.framework.ext.expression.evaluator.Evaluator;

import java.util.List;

/**
 * 数组常量节点，如 [1, 2, "hello", true]
 */
public class ArrayLiteralNode extends ExpressionNode {
    private final List<ExpressionNode> elements;

    public ArrayLiteralNode(List<ExpressionNode> elements) {
        this.elements = elements;
    }

    public List<ExpressionNode> getElements() {
        return elements;
    }

    @Override
    public Object accept(Evaluator visitor, EvaluationContext context) {
        return visitor.visitArrayLiteral(this, context);
    }
}