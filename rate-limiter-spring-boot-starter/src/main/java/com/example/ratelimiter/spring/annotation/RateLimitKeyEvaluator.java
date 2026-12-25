package com.example.ratelimiter.spring.annotation;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Evaluates {@link RateLimit#key()} SpEL expressions. Parsed expressions are cached. */
public final class RateLimitKeyEvaluator {

    private static final boolean WEB_PRESENT = ClassUtils.isPresent(
            "org.springframework.web.context.request.RequestContextHolder", RateLimitKeyEvaluator.class.getClassLoader())
            && ClassUtils.isPresent("jakarta.servlet.http.HttpServletRequest",
                    RateLimitKeyEvaluator.class.getClassLoader());

    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();
    private final Map<String, Expression> cache = new ConcurrentHashMap<>();
    private final BeanFactory beanFactory;

    public RateLimitKeyEvaluator(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    public String evaluate(String expression, KeyResolver.Invocation invocation) {
        Expression parsed = cache.computeIfAbsent(expression, parser::parseExpression);
        Method method = invocation.method();
        MethodBasedEvaluationContext context = new MethodBasedEvaluationContext(
                invocation.target(), method, invocation.args(), parameterNames);
        context.setVariable("args", invocation.args());
        if (beanFactory != null) {
            context.setBeanResolver(new BeanFactoryResolver(beanFactory));
        }
        if (WEB_PRESENT) {
            WebVariables.addRequest(context);
        }
        Object value = parsed.getValue(context);
        return value == null ? null : value.toString();
    }

    /** Isolated so that non-web applications never load servlet classes. */
    private static final class WebVariables {
        static void addRequest(MethodBasedEvaluationContext context) {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                context.setVariable("request", attributes.getRequest());
            }
        }
    }
}
