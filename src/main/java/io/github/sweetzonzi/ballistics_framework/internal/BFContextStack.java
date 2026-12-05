package io.github.sweetzonzi.ballistics_framework.internal;

import io.github.sweetzonzi.ballistics_framework.BallisticsFramework;
import io.github.sweetzonzi.ballistics_framework.api.BFDamageApi;
import io.github.sweetzonzi.ballistics_framework.api.BFDamageContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * ThreadLocal 上下文栈（内部实现）。
 * <p>
 * 管理 {@code ThreadLocal<Deque<StackEntry>>} 的压栈/出栈/查询。
 * 栈元素为 {@code (target, context)} 对，用于精确判断"当前上下文的所属实体"，
 * 从而区分同一调用链内的重入（同一目标）与副作用产生的新伤害（不同目标，如荆棘反伤）。
 * <p>
 * 仅被 {@code BFDamageApi} 和 mixin 类调用，不暴露给外部 mod。
 */
public final class BFContextStack {

    public static final BFContextStack INSTANCE = new BFContextStack();

    private final ThreadLocal<Deque<Entry>> stack = ThreadLocal.withInitial(ArrayDeque::new);

    private BFContextStack() {}

    private static final class Entry {
        private final Object target;
        private BFDamageContext ctx;

        private Entry(Object target, BFDamageContext ctx) {
            this.target = target;
            this.ctx = ctx;
        }
    }

    /**
     * 压栈。
     *
     * @param target 当前伤害的目标实体
     * @param ctx    当前伤害的上下文
     */
    public void push(Object target, BFDamageContext ctx) {
        stack.get().push(new Entry(target, ctx));
    }

    /**
     * 更新当前伤害的阶段上下文，保留栈顶所属目标和下层栈帧。
     *
     * @param ctx 当前结算层应当暴露的上下文
     * @throws java.util.NoSuchElementException 当前线程没有伤害栈帧
     */
    public void replaceContext(BFDamageContext ctx) {
        stack.get().getFirst().ctx = ctx;
    }

    /**
     * 出栈。
     * <p>
     * 正常情况下栈不应为空——push/pop 由 {@link BFDamageApi#hurt} 与
     * {@link BFDamageApi#deliverTo} 的 try/finally 保证成对出现。
     * 若栈为空说明调用链出现不匹配的 bug（例如在协议管线外误调 pop，
     * 或 push 后由于异常未正确执行 finally 块导致栈帧泄漏但后续某次 pop 意外匹配），
     * 此时记录错误日志以便调试定位。
     */
    public void pop() {
        Deque<Entry> deque = stack.get();
        if (deque.isEmpty()) {
            BallisticsFramework.LOGGER.error(
                    "BFContextStack.pop() 调用时栈已为空，表明存在 push/pop 不匹配的 bug。"
                            + " 请检查 BFDamageApi.hurt() / BFDamageApi.deliverTo() 的 try/finally 是否正确配对，"
                            + " 或是否有代码在协议管线外误调了 pop()。");
            return;
        }
        deque.pop();
    }

    /**
     * 检查栈顶上下文的所属者是否为给定的目标。
     * <p>
     * 用于 mixin 中的重入守卫：如果当前栈顶的 target 与调用 {@code hurt()} 的实体相同，
     * 说明是在协议管线内部调用，不应再次拦截。
     * <p>
     * 同一判据也被 {@link BFDamageApi#deliverTo} 用作入口自检。两者语义不同：
     * 本方法只回答"栈顶是不是这个目标"，既不搜索整个栈、也不回答"这次伤害是否已经投递过"。
     * 因此投递期压栈后，承载者的 {@code hurt} 会被重入守卫放行；而承载者已在栈顶时，
     * 投递入口会拒绝这次投递。
     *
     * @param target 要检查的目标
     * @return true 如果栈非空且栈顶 target 与参数相同
     */
    public boolean hasContextFor(Object target) {
        Deque<Entry> deque = stack.get();
        return !deque.isEmpty() && deque.peek().target == target;
    }

    /**
     * 获取栈顶匹配目标的协议上下文。
     * <p>
     * 遍历栈时只匹配栈顶元素（即当前嵌套层级最深的那一层协议调用），
     * 这是因为同一线程中可能因协议管线嵌套产生多层栈帧，而每一层的
     * target 不同——栈顶始终代表"最内层"正在执行的协议伤害。
     * push/pop 由 {@link BFDamageApi#hurt}
     * 的 try/finally 保证成对出现，因此不存在栈帧错位。
     *
     * @param target 要获取上下文的目标（使用 {@code ==} 引用比较）
     * @return 栈顶上下文，栈为空或栈顶 target 不匹配时返回 null
     */
    @Nullable
    public BFDamageContext getContextFor(Object target) {
        Deque<Entry> deque = stack.get();
        if (deque.isEmpty()) return null;
        Entry top = deque.peek();
        return top.target == target ? top.ctx : null;
    }
}
