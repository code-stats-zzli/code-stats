package com.omni.framework.extend.expression.evaluator;

import com.omni.framework.extend.expression.EvaluationContext;
import com.omni.framework.extend.expression.ExpressionException;
import com.omni.framework.extend.expression.ast.*;
import com.omni.framework.extend.expression.util.ReflectUtils;
import com.omni.framework.extend.expression.util.TypeUtils;

import java.lang.reflect.Array;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class StandardEvaluator implements Evaluator {

    @Override
    public Object visitLiteral(LiteralNode node, EvaluationContext context) {
        return node.getValue();  // 现在已经是强类型对象了
    }

    @Override
    public Object visitVariable(VariableNode node, EvaluationContext context) {
        return context.getVariable(node.getName());
    }

    @Override
    public Object visitUnary(UnaryNode node, EvaluationContext context) {
        Object operand = evaluate(node.getOperand(), context);
        String op = node.getOperator();
        switch (op) {
            case "-": return TypeUtils.negate(operand);
            case "+": return TypeUtils.plus(operand);
            case "!": return !TypeUtils.toBoolean(operand);
            case "~": return TypeUtils.bitwiseNot(operand);
            default: throw new ExpressionException("Unsupported unary operator: " + op);
        }
    }

    @Override
    public Object visitBinary(BinaryNode node, EvaluationContext context) {
        Object left = evaluate(node.getLeft(), context);
        Object right = evaluate(node.getRight(), context);
        String op = node.getOperator();
        switch (op) {
            case "+": return TypeUtils.add(left, right);
            case "-": return TypeUtils.subtract(left, right);
            case "*": return TypeUtils.multiply(left, right);
            case "/": return TypeUtils.divide(left, right);
            case "%": return TypeUtils.modulus(left, right);
            case "&&": return TypeUtils.toBoolean(left) && TypeUtils.toBoolean(right);
            case "||": return TypeUtils.toBoolean(left) || TypeUtils.toBoolean(right);
            case "==": return TypeUtils.equals(left, right);
            case "!=": return !TypeUtils.equals(left, right);
            case "<": return TypeUtils.compare(left, right) < 0;
            case "<=": return TypeUtils.compare(left, right) <= 0;
            case ">": return TypeUtils.compare(left, right) > 0;
            case ">=": return TypeUtils.compare(left, right) >= 0;
            case "&": return TypeUtils.bitwiseAnd(left, right);
            case "|": return TypeUtils.bitwiseOr(left, right);
            case "^": return TypeUtils.bitwiseXor(left, right);
            case "<<": return TypeUtils.shiftLeft(left, right);
            case ">>": return TypeUtils.shiftRight(left, right);
            case ">>>": return TypeUtils.unsignedShiftRight(left, right);
            default: throw new ExpressionException("Unsupported binary operator: " + op);
        }
    }

    @Override
    public Object visitTernary(TernaryNode node, EvaluationContext context) {
        boolean condition = TypeUtils.toBoolean(evaluate(node.getCondition(), context));
        return evaluate(condition ? node.getThenBranch() : node.getElseBranch(), context);
    }

    @Override
    public Object visitMethodCall(MethodCallNode node, EvaluationContext context) {
        Object target = null;
        if (node.getTarget() != null) {
            target = evaluate(node.getTarget(), context);
        }
        Object[] args = node.getArguments().stream()
                .map(arg -> evaluate(arg, context))
                .toArray();

        if (target != null) {
            return ReflectUtils.invokeMethod(target, node.getName(), args);
        }

        if (context.containsFunction(node.getName())) {
            return context.callFunction(node.getName(), args);
        } else {
            return ReflectUtils.invokeStaticMethod(node.getName(), args);
        }
    }

    @Override
    public Object visitPropertyAccess(PropertyAccessNode node, EvaluationContext context) {
        Object target = evaluate(node.getTarget(), context);
        return context.getProperty(target, node.getProperty());
    }

    @Override
    public Object visitAssignment(AssignmentNode node, EvaluationContext context) {
        Object value = evaluate(node.getValue(), context);
        context.setVariable(node.getVariable().getName(), value);
        return value;
    }

    @Override
    public Object visitArrayAccess(ArrayAccessNode node, EvaluationContext context) {
        Object target = evaluate(node.getTarget(), context);
        Object index = evaluate(node.getIndex(), context);
        if (target == null) {
            throw new ExpressionException("Cannot access index of null");
        }
        if (target.getClass().isArray()) {
            int idx = TypeUtils.toInteger(index);
            return Array.get(target, idx);
        } else if (target instanceof List) {
            int idx = TypeUtils.toInteger(index);
            return ((List<?>) target).get(idx);
        } else if (target instanceof Map) {
            return ((Map<?, ?>) target).get(index);
        } else {
            throw new ExpressionException("Unsupported array access target: " + target.getClass());
        }
    }

    // ★★★★★ 新增：数组常量求值 ★★★★★
    @Override
    public Object visitArrayLiteral(ArrayLiteralNode node, EvaluationContext context) {
        return node.getElements().stream()
                .map(expr -> evaluate(expr, context))
                .collect(Collectors.toList());
    }

    public Object evaluate(ExpressionNode node, EvaluationContext context) {
        return node.accept(this, context);
    }
}