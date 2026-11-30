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
package org.drools.testcoverage.regression;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.stream.Stream;

import org.drools.testcoverage.common.KieSessionTest;
import org.drools.testcoverage.common.model.Promotion;
import org.drools.testcoverage.common.util.KieBaseTestConfiguration;
import org.drools.testcoverage.common.util.KieBaseUtil;
import org.drools.testcoverage.common.util.KieSessionTestConfiguration;
import org.drools.testcoverage.common.util.KieUtil;
import org.drools.testcoverage.common.util.TestParametersUtil2;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.kie.api.KieBase;
import org.kie.api.io.Resource;
import org.kie.api.marshalling.Marshaller;
import org.kie.api.runtime.KieSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.testcoverage.common.util.KieUtil.getServices;

public class LogicalInsertionsSerializationTest extends KieSessionTest {

    private static final String DRL_FILE = "logical-insertion.drl";

    @TempDir
    public File name;

    @org.junit.jupiter.api.BeforeEach
    public void setUpDeserializationFilter() {
        System.setProperty(org.drools.core.util.KeyStoreConstants.PROP_ALLOWED_DESER_CLASS_PATTERNS,
                "org.drools.testcoverage.regression.Person;" +
                "org.drools.testcoverage.regression.Employee");
    }

    @org.junit.jupiter.api.AfterEach
    public void clearDeserializationFilter() {
        System.clearProperty(org.drools.core.util.KeyStoreConstants.PROP_ALLOWED_DESER_CLASS_PATTERNS);
    }

    public static Stream<Arguments> parameters() {
        return TestParametersUtil2.getKieBaseAndStatefulKieSessionConfigurations().stream();
    }

    @ParameterizedTest(name = "{1}" + " (from " + "{0}" + ")")
	@MethodSource("parameters")
    public void testSerializeAndDeserializeSession(KieBaseTestConfiguration kieBaseTestConfiguration,
            KieSessionTestConfiguration kieSessionTestConfiguration)  throws Exception {
    	createKieSession(kieBaseTestConfiguration, kieSessionTestConfiguration);
        KieSession ksession = session.getStateful();
        File tempFile = File.createTempFile("Junit5", "serializeAndDeserializeSession", name);

        ksession.fireAllRules();

        try (OutputStream fos = new FileOutputStream(tempFile)) {
            Marshaller marshaller = getServices().getMarshallers().newMarshaller(getKbase());
            marshaller.marshall(fos, ksession);
        }

        try (InputStream fis = new FileInputStream(tempFile)) {
            Marshaller marshaller = getServices().getMarshallers().newMarshaller(getKbase());
            marshaller.unmarshall(fis, ksession);
        }

        ksession.insert(new Promotion("Claire", "Scientist"));
        int firedRules = ksession.fireAllRules();

        assertThat(firedRules).isEqualTo(1);
    }

    public static Stream<KieBaseTestConfiguration> equalityParameters() {
        return TestParametersUtil2.getKieBaseCloudConfigurations(true, true).stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("equalityParameters")
    public void testInsertLogicalOnAlreadyStatedFactSurvivesMarshalling(KieBaseTestConfiguration kieBaseTestConfiguration) throws Exception {
        // incubator-kie-issues#7315
        final String drl =
                "package repro;\n" +
                "rule \"Logical result\"\n" +
                "when\n" +
                "    Integer(this == 1)\n" +
                "then\n" +
                "    insertLogical(\"result\");\n" +
                "end\n";

        final KieBase kbase = KieBaseUtil.getKieBaseFromKieModuleFromDrl("insert-logical-on-stated", kieBaseTestConfiguration, drl);
        final Marshaller marshaller = getServices().getMarshallers().newMarshaller(kbase);

        final KieSession ksession = kbase.newKieSession();
        try {
            ksession.insert("result");
            ksession.insert(1);
            ksession.fireAllRules();

            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            marshaller.marshall(baos, ksession);
            final KieSession restored = marshaller.unmarshall(new ByteArrayInputStream(baos.toByteArray()));
            try {
                assertThat(new ArrayList<Object>(restored.getObjects())).containsExactlyInAnyOrder("result", 1);

                // the restored session must behave like the original one when the stated fact is deleted
                restored.delete(restored.getFactHandle("result"));
                restored.fireAllRules();
                assertThat(new ArrayList<Object>(restored.getObjects())).containsExactly(1);
            } finally {
                restored.dispose();
            }
        } finally {
            ksession.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("equalityParameters")
    public void testInsertStatedOnAlreadyLogicalFactSurvivesMarshalling(KieBaseTestConfiguration kieBaseTestConfiguration) throws Exception {
        // incubator-kie-issues#7315, reverse order: the fact is inserted logically first and stated afterwards
        final String drl =
                "package repro;\n" +
                "rule \"Logical result\"\n" +
                "when\n" +
                "    Integer(this == 1)\n" +
                "then\n" +
                "    insertLogical(\"result\");\n" +
                "end\n";

        final KieBase kbase = KieBaseUtil.getKieBaseFromKieModuleFromDrl("insert-stated-on-logical", kieBaseTestConfiguration, drl);
        final Marshaller marshaller = getServices().getMarshallers().newMarshaller(kbase);

        final KieSession ksession = kbase.newKieSession();
        try {
            ksession.insert(1);
            ksession.fireAllRules();
            ksession.insert("result");
            ksession.fireAllRules();

            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            marshaller.marshall(baos, ksession);
            final KieSession restored = marshaller.unmarshall(new ByteArrayInputStream(baos.toByteArray()));
            try {
                assertThat(new ArrayList<Object>(restored.getObjects()))
                        .containsExactlyInAnyOrderElementsOf(new ArrayList<Object>(ksession.getObjects()));

                // deleting the stated fact must give the same result in the original and in the restored session
                ksession.delete(ksession.getFactHandle("result"));
                ksession.fireAllRules();
                restored.delete(restored.getFactHandle("result"));
                restored.fireAllRules();
                assertThat(new ArrayList<Object>(restored.getObjects()))
                        .containsExactlyInAnyOrderElementsOf(new ArrayList<Object>(ksession.getObjects()));
            } finally {
                restored.dispose();
            }
        } finally {
            ksession.dispose();
        }
    }

    private KieBase getKbase() {
        return session.isStateful() ? session.getStateful().getKieBase() : session.getStateless().getKieBase();
    }

    @Override
    protected Resource[] createResources() {
        return KieUtil.createResources(DRL_FILE, LogicalInsertionsSerializationTest.class);
    }
}
