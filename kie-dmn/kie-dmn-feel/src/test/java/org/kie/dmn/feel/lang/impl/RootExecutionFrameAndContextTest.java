/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.kie.dmn.feel.lang.impl;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.kie.dmn.feel.lang.EvaluationContext;
import org.kie.dmn.feel.lang.FEELDialect;
import org.kie.dmn.feel.runtime.FEELFunction;
import org.kie.dmn.feel.util.ClassLoaderUtil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RootExecutionFrameAndContextTest {

    @Test
    void testRootExecutionFrameSingletonAndImmutability() {
        ExecutionFrame root = RootExecutionFrame.INSTANCE;
        assertThat(root).isNotNull();
        assertThat(root.getAllValues()).isEmpty();
        assertThat(root.getRootObject()).isNull();

        assertThat(root.isDefined("string")).isTrue();
        assertThat(root.isDefined("date")).isTrue();
        assertThat(root.isDefined("abs")).isTrue();
        assertThat(root.isDefined("nonExistentSymbol")).isFalse();

        assertThat(root.getValue("string")).isInstanceOf(FEELFunction.class);
        assertThat(root.getValue("date")).isInstanceOf(FEELFunction.class);
        assertThat(root.getValue("abs")).isInstanceOf(FEELFunction.class);
        assertThat(root.getValue("nonExistentSymbol")).isNull();

        assertThatThrownBy(() -> root.setValue("a", 1))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> root.setRootObject(new Object()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void testExecutionFrameImplDelegation() {
        ExecutionFrameImpl parent = new ExecutionFrameImpl(RootExecutionFrame.INSTANCE);
        parent.setValue("a", 100);

        ExecutionFrameImpl child = new ExecutionFrameImpl(parent);
        child.setValue("b", 200);

        assertThat(child.getAllValues()).containsExactly(Map.entry("b", 200));
        assertThat(parent.getAllValues()).containsExactly(Map.entry("a", 100));

        // Child resolves own variable
        assertThat(child.getValue("b")).isEqualTo(200);
        assertThat(child.isDefined("b")).isTrue();

        // Child delegates to parent
        assertThat(child.getValue("a")).isEqualTo(100);
        assertThat(child.isDefined("a")).isTrue();

        // Child delegates to root frame for built-in functions
        assertThat(child.getValue("string")).isInstanceOf(FEELFunction.class);
        assertThat(child.isDefined("string")).isTrue();

        // Shadowing built-in function
        child.setValue("string", "customValue");
        assertThat(child.getValue("string")).isEqualTo("customValue");
        assertThat(child.getAllValues()).containsEntry("string", "customValue");

        // Parent still delegates to built-in function
        assertThat(parent.getValue("string")).isInstanceOf(FEELFunction.class);
    }

    @Test
    void testEvaluationContextImplDoesNotCopyRootExecutionFrame() {
        EvaluationContext ctx = new EvaluationContextImpl(
                ClassLoaderUtil.findDefaultClassLoader(),
                new FEELEventListenersManager(),
                FEELDialect.FEEL);

        // getAllValues should not contain built-in functions
        assertThat(ctx.getAllValues()).isEmpty();

        // Built-in functions must still be accessible via getValue and isDefined
        assertThat(ctx.isDefined("string")).isTrue();
        assertThat(ctx.isDefined("abs")).isTrue();
        assertThat(ctx.isDefined("date")).isTrue();
        assertThat(ctx.isDefined("unknownVar")).isFalse();

        assertThat(ctx.getValue("string")).isInstanceOf(FEELFunction.class);
        assertThat(ctx.getValue("abs")).isInstanceOf(FEELFunction.class);
        assertThat(ctx.getValue("unknownVar")).isNull();

        // Setting a user variable
        ctx.setValue("x", "hello");
        assertThat(ctx.getValue("x")).isEqualTo("hello");
        assertThat(ctx.isDefined("x")).isTrue();
        assertThat(ctx.getAllValues()).containsExactly(Map.entry("x", "hello"));
    }

    @Test
    void testEvaluationContextImplNestedFramesAndShadowing() {
        EvaluationContext ctx = new EvaluationContextImpl(
                ClassLoaderUtil.findDefaultClassLoader(),
                new FEELEventListenersManager(),
                FEELDialect.FEEL);

        ctx.setValue("x", "foo");
        ctx.setValue("y", "bar");

        assertThat(ctx.getAllValues()).containsOnly(Map.entry("x", "foo"), Map.entry("y", "bar"));

        ctx.enterFrame();
        ctx.setValue("y", "bar2");
        ctx.setValue("z", "baz");

        // Stack has 2 frames; child shadows y and adds z
        assertThat(ctx.getValue("x")).isEqualTo("foo");
        assertThat(ctx.getValue("y")).isEqualTo("bar2");
        assertThat(ctx.getValue("z")).isEqualTo("baz");
        assertThat(ctx.getValue("string")).isInstanceOf(FEELFunction.class);

        Map<String, Object> allValues = ctx.getAllValues();
        assertThat(allValues).containsOnly(Map.entry("x", "foo"), Map.entry("y", "bar2"), Map.entry("z", "baz"));
        assertThat(allValues).doesNotContainKey("string");
        assertThat(allValues).doesNotContainKey("abs");

        ctx.exitFrame();

        // After exitFrame, back to parent frame
        assertThat(ctx.getValue("x")).isEqualTo("foo");
        assertThat(ctx.getValue("y")).isEqualTo("bar");
        assertThat(ctx.getValue("z")).isNull();
        assertThat(ctx.getAllValues()).containsOnly(Map.entry("x", "foo"), Map.entry("y", "bar"));
    }

    @Test
    void testEvaluationContextCurrentCloning() {
        EvaluationContext ctx = new EvaluationContextImpl(
                ClassLoaderUtil.findDefaultClassLoader(),
                new FEELEventListenersManager(),
                FEELDialect.FEEL);

        ctx.setValue("var1", "hello");

        EvaluationContext current = ctx.current();
        assertThat(current.getAllValues()).containsExactly(Map.entry("var1", "hello"));
        assertThat(current.getValue("var1")).isEqualTo("hello");
        assertThat(current.getValue("string")).isInstanceOf(FEELFunction.class);
        assertThat(current.isDefined("string")).isTrue();
    }
}
