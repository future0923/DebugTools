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

import io.github.future0923.debug.tools.base.constants.ProjectConstants;
import io.github.future0923.debug.tools.base.logging.Logger;
import io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.dto.MyBatisPlusEntityReloadDTO;
import io.github.future0923.debug.tools.hotswap.core.plugin.mybatis.utils.MyBatisUtils;
import io.github.future0923.debug.tools.hotswap.core.util.ReflectionHelper;
import org.apache.ibatis.binding.MapperRegistry;
import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.mapper.ClassPathMapperScanner;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 重载 MyBatisPlus Entity 资源
 *
 * @author future0923
 */
public class MyBatisPlusEntityReload extends AbstractMyBatisResourceReload<MyBatisPlusEntityReloadDTO> {

    private static final Logger logger = Logger.getLogger(MyBatisPlusEntityReload.class);

    private static final Set<String> RELOADING_CLASS = ConcurrentHashMap.newKeySet();

    private MyBatisPlusEntityReload() {
    }

    @Override
    protected void doReload(MyBatisPlusEntityReloadDTO dto) throws Exception {
        Class<?> clazz = dto.getClazz();
        String className = clazz.getName();
        ClassLoader classLoader = dto.getUserClassLoader();
        // 同类中取重
        if (!RELOADING_CLASS.add(className)) {
            if (ProjectConstants.DEBUG) {
                logger.info("{} plus reload task is already running, skip.", className);
            }
            return;
        }
        try {
            logger.debug("reload class: {}", className);
            ClassPathMapperScanner mapperScanner = MyBatisSpringResourceManager.getMapperScanner();
            if (mapperScanner == null) {
                logger.debug("mapperScanner is null");
                return;
            }
            Set<Configuration> configurationList = MyBatisSpringResourceManager.getConfigurationList();
            if (configurationList.isEmpty()) {
                logger.debug("mybatis configuration is empty");
                return;
            }
            // 不同类中串行
            Object lock = MyBatisUtils.getLock(className);
            synchronized (lock) {
                for (Configuration configuration : configurationList) {
                    Class<? extends Configuration> configurationClass = configuration.getClass();
                    if (configurationClass.getName().equals("com.baomidou.mybatisplus.core.MybatisConfiguration")) {
                        MapperRegistry mapperRegistry = configuration.getMapperRegistry();
                        Collection<Class<?>> mappers = mapperRegistry.getMappers();
                        List<Class<?>> mapperClassList = new LinkedList<>();
                        for (Class<?> mapper : mappers) {
                            Type[] genericInterfaces = mapper.getGenericInterfaces();
                            for (Type genericInterface : genericInterfaces) {
                                if (genericInterface instanceof ParameterizedType) {
                                    ParameterizedType parameterizedType = (ParameterizedType) genericInterface;
                                    Type[] actualTypeArguments = parameterizedType.getActualTypeArguments();
                                    if (actualTypeArguments.length > 0) {
                                        Type modelType = Arrays.stream(actualTypeArguments).filter(type -> type.getTypeName().equals(clazz.getTypeName())).findAny().orElse(null);
                                        if (modelType != null) {
                                            mapperClassList.add(mapper);
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                        for (Class<?> mapperClass : mapperClassList) {
                            clearEntityMetadata(configuration, clazz);
                            MyBatisPlusMapperReload.reloadMapperStatements(configuration, mapperClass, classLoader);
                        }
                        logger.reload("reload entity class {}", className);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("refresh mybatis entity error", e);
        } finally {
            RELOADING_CLASS.remove(className);
        }
    }

    private static void clearEntityMetadata(Configuration configuration, Class<?> entityClass)
            throws ReflectiveOperationException {
        ClassLoader classLoader = configuration.getClass().getClassLoader();
        Class<?> reflectionKit = classLoader.loadClass("com.baomidou.mybatisplus.core.toolkit.ReflectionKit");
        Map<?, ?> classFieldCache = (Map<?, ?>) ReflectionHelper.get(null, reflectionKit, "CLASS_FIELD_CACHE");
        classFieldCache.remove(entityClass);

        Class<?> tableInfoHelper = classLoader.loadClass("com.baomidou.mybatisplus.core.metadata.TableInfoHelper");
        try {
            tableInfoHelper.getMethod("remove", Class.class).invoke(null, entityClass);
        } catch (NoSuchMethodException ignored) {
            Map<?, ?> tableInfoCache = (Map<?, ?>) ReflectionHelper.get(null, tableInfoHelper, "TABLE_INFO_CACHE");
            tableInfoCache.remove(entityClass);
        }

        if (configuration.getReflectorFactory() instanceof DefaultReflectorFactory) {
            Map<?, ?> reflectorMap = (Map<?, ?>) ReflectionHelper.get(configuration.getReflectorFactory(), "reflectorMap");
            reflectorMap.remove(entityClass);
        }
    }
}
