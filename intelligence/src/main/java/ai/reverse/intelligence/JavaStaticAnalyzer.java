package ai.reverse.intelligence;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.expr.*;
import java.math.BigInteger;
import java.util.*;

/** Small deterministic AST rule adapter. No target bytecode or build is executed. */
public final class JavaStaticAnalyzer {
    public static final String VERSION="reverse-java-ast/1";
    public record Issue(String rule, int startLine, int endLine, String expected, String actual,
                        String status, String verificationMethod, String oracleType) {}
    public List<Issue> analyze(CompilationUnit unit) {
        var result=new ArrayList<Issue>();
        unit.findAll(BinaryExpr.class).stream()
            .filter(e -> e.getOperator()==BinaryExpr.Operator.DIVIDE || e.getOperator()==BinaryExpr.Operator.REMAINDER)
            .filter(e -> integer(e.getRight()).map(BigInteger.ZERO::equals).orElse(false))
            .forEach(e -> {
                // Without type resolution only an integral literal left operand proves integral arithmetic.
                if(integer(e.getLeft()).isPresent()) e.getRange().ifPresent(r -> result.add(new Issue("JAVA_INTEGRAL_ZERO_DIVISOR",r.begin.line,r.end.line,
                    "Integral divisor must be nonzero","Integral literal expression has a zero divisor","VERIFIED","STATIC","JAVA_LANGUAGE_SPECIFICATION_15_17")));
            });
        unit.findAll(ArrayCreationExpr.class).forEach(array -> array.getLevels().forEach(level -> level.getDimension().ifPresent(dimension -> {
            if(integer(dimension).map(n -> n.signum()<0).orElse(false)) dimension.getRange().ifPresent(r -> result.add(new Issue("JAVA_NEGATIVE_ARRAY_SIZE",r.begin.line,r.end.line,
                "Array dimension must be nonnegative","Array dimension is a negative integral literal","VERIFIED","STATIC","JAVA_LANGUAGE_SPECIFICATION_15_10")));
        })));
        return List.copyOf(result);
    }
    private Optional<BigInteger> integer(Expression e) {
        try {
            if(e instanceof EnclosedExpr enclosed) return integer(enclosed.getInner());
            if(e instanceof UnaryExpr unary && unary.getOperator()==UnaryExpr.Operator.MINUS) return integer(unary.getExpression()).map(BigInteger::negate);
            if(e instanceof UnaryExpr unary && unary.getOperator()==UnaryExpr.Operator.PLUS) return integer(unary.getExpression());
            String value;
            if(e instanceof IntegerLiteralExpr literal) value=literal.getValue();
            else if(e instanceof LongLiteralExpr literal) value=literal.getValue().replaceAll("[lL]$","");
            else return Optional.empty();
            value=value.replace("_","");
            // Hex/octal may encode negative two's-complement values; exclude until type resolution exists.
            if(!value.matches("0|[1-9][0-9]*")) return Optional.empty();
            BigInteger number=new BigInteger(value);
            if(number.compareTo(BigInteger.valueOf(Long.MAX_VALUE))>0) return Optional.empty();
            return Optional.of(number);
        } catch(NumberFormatException invalid) { return Optional.empty(); }
    }
}
