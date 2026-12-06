package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Remembers an answer for the length of one HTTP request, so the same question is asked once.
 *
 * <p>Outside a request (Kafka listeners, schedulers, plain unit tests) there is nothing to hang the answer on and
 * the call runs every time. A supplier that throws stores nothing: a failure is never remembered as an answer.</p>
 */
final class RequestMemo {

    /** Request attribute that holds the answers. */
    private static final String ATTRIBUTE = RequestMemo.class.getName();

    private RequestMemo() {
    }

    /**
     * The remembered answer for the key, or the supplier's, remembered from now on.
     *
     * @param key      what was asked, with every part that changes the answer
     * @param supplier asks for real
     * @param <T>      the answer
     * @return the answer
     */
    @SuppressWarnings("unchecked")
    static <T> T of(final Object key, final Supplier<T> supplier) {
        final RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) {
            return supplier.get();
        }
        final Map<Object, Object> answers;
        synchronized (request) {
            Map<Object, Object> found = (Map<Object, Object>) request.getAttribute(ATTRIBUTE,
                    RequestAttributes.SCOPE_REQUEST);
            if (found == null) {
                found = new ConcurrentHashMap<>();
                request.setAttribute(ATTRIBUTE, found, RequestAttributes.SCOPE_REQUEST);
            }
            answers = found;
        }
        return (T) answers.computeIfAbsent(key, ignored -> supplier.get());
    }
}
