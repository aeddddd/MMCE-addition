package com.github.aeddddd.mmceaddition.search;

import github.kasuminova.mmce.common.event.recipe.RecipeCheckEvent;
import hellfirepvp.modularmachinery.common.crafting.MachineRecipe;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** MMCE 的返回值泛型引用可选的 CraftTweaker API。只查询有无检查回调，不解析回调类型。 */
final class CheckEvents {
    private static final MethodHandle RECIPE = lookup(MachineRecipe.class, "getRecipeEventHandlers");
    private static final MethodHandle MACHINE = lookup(DynamicMachine.class, "getMachineEventHandlers");

    private CheckEvents() {}

    private static MethodHandle lookup(Class<?> type, String name) {
        try {
            // Class.getMethod 会解析同一类所有方法的参数，包括缺失的 IEventHandler。
            return MethodHandles.publicLookup().findVirtual(type, name, MethodType.methodType(List.class, Class.class));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    static boolean mayHaveCallbacks(Object owner) {
        MethodHandle method = owner instanceof MachineRecipe ? RECIPE : MACHINE;
        try {
            return method == null || method.invoke(owner, RecipeCheckEvent.class) != null;
        } catch (Throwable unavailable) {
            if (unavailable instanceof Error && !(unavailable instanceof LinkageError)) throw (Error) unavailable;
            return true;
        }
    }
}
