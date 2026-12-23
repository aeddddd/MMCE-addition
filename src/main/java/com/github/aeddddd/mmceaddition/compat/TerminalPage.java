package com.github.aeddddd.mmceaddition.compat;

import appeng.helpers.IInterfaceHost;
import com.github.aeddddd.mmceaddition.tile.TileMEPatternAssembly;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** AE2UEL 每条接口记录最多 36 槽。附加页只用作终端 Map 的独立键，不向网络注册节点。 */
public final class TerminalPage {
    private TerminalPage() {}

    public static String name(String base, int page) {
        return base + " [" + (page + 1) + "/" + TileMEPatternAssembly.PAGES + "]";
    }

    public static IInterfaceHost key(TileMEPatternAssembly owner, int page) {
        if (page == 0) return owner;
        return (IInterfaceHost) Proxy.newProxyInstance(IInterfaceHost.class.getClassLoader(),
                new Class<?>[]{IInterfaceHost.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        if ("equals".equals(method.getName())) return proxy == args[0];
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                        return name(owner.toString(), page);
                    }
                    try {
                        return method.invoke(owner, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
    }
}
