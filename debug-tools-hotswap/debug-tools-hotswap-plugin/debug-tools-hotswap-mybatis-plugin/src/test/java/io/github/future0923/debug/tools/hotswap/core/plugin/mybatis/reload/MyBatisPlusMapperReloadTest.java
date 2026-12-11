/*
 * Copyright (C) 2024-2025 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.reload;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.dto.MyBatisPlusEntityReloadDTO;
import io.github.future0923.debug.tools.hotswap.core.util.ReflectionHelper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.reflection.Reflector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.mapper.ClassPathMapperScanner;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MyBatis-Plus 环境下 mapper 热重载回归测试。
 * <p>
 * 覆盖 bug：DebugTools 的 {@link MyBatisPlusMapperReload} 调用 MP 的 removeMapper + addMapper 后，
 * mappedStatements 中该 mapper 的全部 statement（含 XML 定义的）被 removeMapper 清空，而 addMapper
 * 内部 MapperAnnotationBuilder.parse() 因 loadedResources 中 "namespace:xxx" 标记未移除而跳过
 * loadXmlResource，XML statement 不会自动恢复，导致该 mapper 的 XML 方法全部报
 * Invalid bound statement (not found)。
 * </p>
 */
class MyBatisPlusMapperReloadTest {

    private static final String XML_RESOURCE = "mapper/ReloadPlusTestMapper.xml";

    private static final String NAMESPACE = "io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.reload.MyBatisPlusMapperReloadTest$ReloadPlusTestMapper";

    /**
     * 测试启动时 XMLMapperBuilder 构造传入的 resource 字符串与 Spring 环境一致：
     * SqlSessionFactoryBean 传的是 {@code resource.toString()}（如 "class path resource [xxx]"），
     * 该字符串就是 loadedResources 中的 key。
     */
    private static final String KEY_FORMAT = "class path resource [" + XML_RESOURCE + "]";

    private MybatisConfiguration configuration;

    @BeforeEach
    void setUp() throws Exception {
        configuration = new MybatisConfiguration();
        // 清理其他测试可能残留的静态状态
        MyBatisSpringResourceManager.getConfigurationList().clear();
        MyBatisSpringResourceManager.registerConfiguration(configuration);
        MyBatisSpringResourceManager.addMapperLocations(new String[]{"classpath*:" + XML_RESOURCE});
        // 模拟启动：SqlSessionFactoryBean 解析 XML（会写入 loadedResources 的 key 并 addMapper）
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(XML_RESOURCE)) {
            XMLMapperBuilder xmlMapperBuilder = new XMLMapperBuilder(
                    is, configuration, KEY_FORMAT, configuration.getSqlFragments());
            xmlMapperBuilder.parse();
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        Field field = MyBatisSpringResourceManager.class.getDeclaredField("mapperLocations");
        field.setAccessible(true);
        Set<String> mapperLocations = (Set<String>) field.get(null);
        mapperLocations.clear();
        MyBatisSpringResourceManager.getConfigurationList().clear();
    }

    /**
     * 复现 bug：removeMapper + addMapper 后 XML statement 丢失；
     * 验证修复：重新解析 XML 后 XML statement 恢复。
     */
    @Test
    void mapperReloadRebuildsXmlAnnotationAndCrudStatements() {
        MappedStatement xml = configuration.getMappedStatement(NAMESPACE + ".selectXml");
        MappedStatement annotation = configuration.getMappedStatement(NAMESPACE + ".selectAnn");
        MappedStatement crud = configuration.getMappedStatement(NAMESPACE + ".insert");

        reloadMapper();

        assertNotSame(xml, configuration.getMappedStatement(xml.getId()));
        assertNotSame(annotation, configuration.getMappedStatement(annotation.getId()));
        assertNotSame(crud, configuration.getMappedStatement(crud.getId()));
        assertTrue(configuration.hasMapper(ReloadPlusTestMapper.class));
    }

    /**
     * 修复不应影响其他 mapper：重载 mapperA 时 mapperB 的 statement 保持原样
     */
    @Test
    void reloadOneMapperDoesNotAffectOthers() {
        configuration.addMapper(OtherMapper.class);
        String statementId = OtherMapper.class.getName() + ".selectOther";
        MappedStatement other = configuration.getMappedStatement(statementId);

        reloadMapper();

        assertTrue(configuration.hasMapper(OtherMapper.class));
        assertSame(other, configuration.getMappedStatement(statementId));
    }

    @Test
    void reloadMapperWithoutCrudInjection() {
        configuration.addMapper(OtherMapper.class);
        String statementId = OtherMapper.class.getName() + ".selectOther";
        MappedStatement before = configuration.getMappedStatement(statementId);

        MyBatisPlusMapperReload.reloadMapperStatements(configuration, OtherMapper.class, getClass().getClassLoader());

        assertTrue(configuration.hasMapper(OtherMapper.class));
        assertNotSame(before, configuration.getMappedStatement(statementId));
    }

    /**
     * 用户实际场景：mapperLocations 收集值不匹配（如 mybatis-spring-boot 默认的
     * "classpath:mapper/*.xml, mapper2/*.xml" 模式，PathMatchingResourcePatternResolver 只解析
     * 第一个 classpath 根、匹配不到子模块的 XML），此时必须靠 loadedResources 兜底找回 XML。
     */
    @Test
    void mapperReloadRestoresXmlWhenMapperLocationsMismatch() throws Exception {
        // 清空 mapperLocations，模拟收集到的模式完全匹配不到 XML 的环境
        clearMapperLocations();
        assertTrue(MyBatisSpringResourceManager.getMapperLocations().isEmpty(), "前置：mapperLocations 应已清空");

        reloadMapper();

        assertTrue(configuration.hasStatement(NAMESPACE + ".selectXml"), "loadedResources 兜底应恢复 XML statement");
    }

    /**
     * 实测环境场景（多模块工程）：启动 key 被 XML 重载删掉、只剩一条 {@code file [/C:/...]} 形态的
     * 重复 key（URL.getFile() 产物，带前导斜杠）。修复前这种 key 根本打不开，日志会报
     * "loadedResource key not openable"，XML statement 无法恢复，只能重启。
     */
    @Test
    void mapperReloadRestoresXmlFromLeadingSlashKey() throws Exception {
        clearMapperLocations();
        Set<String> loadedResources = loadedResources();
        // 只保留带前导斜杠的绝对路径 key，复现运行时残留的唯一线索
        loadedResources.remove(KEY_FORMAT);
        File tempXml = File.createTempFile("ReloadPlusTestMapper", ".xml");
        tempXml.deleteOnExit();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(XML_RESOURCE)) {
            Files.copy(is, tempXml.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        String poisonedKey = "file [/" + tempXml.getAbsolutePath().replace('\\', '/') + "]";
        loadedResources.add(poisonedKey);

        reloadMapper();

        assertTrue(configuration.hasStatement(NAMESPACE + ".selectXml"), "前导斜杠形态的 key 必须能打开并恢复 XML statement");
    }

    /**
     * 渐进失效场景：用户反馈“经常这样”，而单次热更正常。多轮 removeMapper+addMapper+XML 找回
     * 交替时，上一轮重新写回的 loadedResources key 必须能被下一轮再次命中，否则从某轮起
     * XML statement 会永久停在“只剩 MP 注入 CRUD”的状态（实测 45→18）。
     */
    @Test
    void repeatedMapperReloadKeepsXmlStatements() throws Exception {
        for (int round = 1; round <= 5; round++) {
            reloadMapper();
            assertTrue(configuration.hasStatement(NAMESPACE + ".selectXml"),
                    "第 " + round + " 轮热重载后 XML statement 应仍存在（当前 loadedResources="
                            + loadedResources().size() + "）");
            assertTrue(configuration.hasStatement(NAMESPACE + ".selectAnn"), "第 " + round + " 轮后注解 statement 应存在");
        }
    }

    @SuppressWarnings("unchecked")
    private Set<String> loadedResources() throws Exception {
        return (Set<String>) ReflectionHelper.get(configuration, "loadedResources");
    }

    @Test
    void entityReloadRebuildsMetadataAndStatementsOnEveryRound() throws Exception {
        Constructor<MyBatisPlusEntityReload> constructor = MyBatisPlusEntityReload.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        MyBatisPlusEntityReload reload = constructor.newInstance();
        MyBatisPlusEntityReloadDTO dto =
                new MyBatisPlusEntityReloadDTO(getClass().getClassLoader(), ReloadPlusTestEntity.class);
        Field scannerField = MyBatisSpringResourceManager.class.getDeclaredField("mapperScanner");
        scannerField.setAccessible(true);
        Object originalScanner = scannerField.get(null);
        scannerField.set(null, new ClassPathMapperScanner(new DefaultListableBeanFactory()));
        try {
            for (int round = 1; round <= 3; round++) {
                TableInfo metadata = TableInfoHelper.getTableInfo(ReloadPlusTestEntity.class);
                assertNotNull(metadata);
                Reflector reflector = configuration.getReflectorFactory().findForClass(ReloadPlusTestEntity.class);
                MappedStatement xml = configuration.getMappedStatement(NAMESPACE + ".selectXml");
                MappedStatement annotation = configuration.getMappedStatement(NAMESPACE + ".selectAnn");
                MappedStatement crud = configuration.getMappedStatement(NAMESPACE + ".insert");

                reload.reload(dto);

                TableInfo updated = TableInfoHelper.getTableInfo(ReloadPlusTestEntity.class);
                assertNotNull(updated);
                assertNotSame(metadata, updated);
                assertNotSame(reflector, configuration.getReflectorFactory().findForClass(ReloadPlusTestEntity.class));
                assertNotSame(xml, configuration.getMappedStatement(xml.getId()));
                assertNotSame(annotation, configuration.getMappedStatement(annotation.getId()));
                assertNotSame(crud, configuration.getMappedStatement(crud.getId()));
                assertTrue(configuration.hasMapper(ReloadPlusTestMapper.class));
            }
        } finally {
            scannerField.set(null, originalScanner);
        }
    }

    private static void clearMapperLocations() throws Exception {
        Field field = MyBatisSpringResourceManager.class.getDeclaredField("mapperLocations");
        field.setAccessible(true);
        Set<String> mapperLocations = (Set<String>) field.get(null);
        mapperLocations.clear();
    }

    private void reloadMapper() {
        MyBatisPlusMapperReload.reloadMapperStatements(configuration, ReloadPlusTestMapper.class,
                getClass().getClassLoader());
    }

    interface OtherMapper {

        @org.apache.ibatis.annotations.Select("select 'other'")
        String selectOther();
    }

    @TableName("reload_plus_test")
    static class ReloadPlusTestEntity {
    }

    interface ReloadPlusTestMapper extends BaseMapper<ReloadPlusTestEntity> {

        String selectXml();

        @org.apache.ibatis.annotations.Select("select 'ann'")
        String selectAnn();
    }

    

    

    

    

    

    

    /**
     * XML 重载的残留清理绝不能碰 mappedStatements。
     * <p>
     * XML 重载只会重新解析 XML 里定义的那部分 statement，若清理时把 MP 注入的 CRUD
     * （selectById/insert/updateById...）一起删掉，它们再也补不回来——实测 mapper 从 45 条掉到 27 条，
     * 且只有在真实多模块工程里才会暴露（本地单测没有 MP CRUD 注入）。
     * </p>
     */
    @Test
    void xmlReloadResidueClearMustNotTouchMappedStatements() {
        int before = MyBatisPlusMapperReload.countNamespaceStatements(configuration, NAMESPACE);
        assertTrue(before > 0, "前置条件：mapper 已注册 statement");
        MyBatisSpringResourceManager.clearNamespaceResidue(configuration, NAMESPACE);
        assertEquals(before, MyBatisPlusMapperReload.countNamespaceStatements(configuration, NAMESPACE),
                "clearNamespaceResidue（XML 重载路径）不得删除 mappedStatements");
        // 重载专用方法则必须能清掉，否则短 key 残留会让 addMapper 的 put 整条忽略
        MyBatisSpringResourceManager.clearNamespaceStatements(configuration, NAMESPACE);
        assertEquals(0, MyBatisPlusMapperReload.countNamespaceStatements(configuration, NAMESPACE),
                "clearNamespaceStatements 应清空该 namespace 的 statement");
    }

}
