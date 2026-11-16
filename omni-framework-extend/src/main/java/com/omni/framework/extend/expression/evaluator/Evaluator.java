package com.omni.framework.extend.expression.evaluator;

import com.omni.framework.extend.expression.EvaluationContext;
import com.omni.framework.extend.expression.ast.*;

public interface Evaluator {
    default Object evaluate(ExpressionNode node, EvaluationContext context) {
        return node.accept(this, context);
    }

    Object visitLiteral(LiteralNode node, EvaluationContext context);
    Object visitVariable(VariableNode node, EvaluationContext context);
    Object visitUnary(UnaryNode node, EvaluationContext context);
    Object visitBinary(BinaryNode node, EvaluationContext context);
    Object visitTernary(TernaryNode node, EvaluationContext context);
    Object visitMethodCall(MethodCallNode node, EvaluationContext context);
    Object visitPropertyAccess(PropertyAccessNode node, EvaluationContext context);
    Object visitAssignment(AssignmentNode node, EvaluationContext context);
    Object visitArrayAccess(ArrayAccessNode node, EvaluationContext context);

    // ★★★★★ 新增：数组常量求值 ★★★★★
    Object visitArrayLiteral(ArrayLiteralNode node, EvaluationContext context);
}