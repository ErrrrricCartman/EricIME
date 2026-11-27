cmake_minimum_required(VERSION 3.18)

project(fcitx5-android-plugin-rime VERSION ${VERSION_NAME})

# For reproducible build
add_link_options("LINKER:--hash-style=gnu,--build-id=none")

# prefab dependency
find_package(fcitx5 REQUIRED CONFIG)
get_target_property(FCITX5_CMAKE_MODULES fcitx5::cmake INTERFACE_INCLUDE_DIRECTORIES)
set(CMAKE_MODULE_PATH ${FCITX5_CMAKE_MODULES} ${CMAKE_MODULE_PATH})

find_package(ECM MODULE)
find_package(Fcitx5Core MODULE)
find_package(Fcitx5Module MODULE)

set(Rime_VERSION "1.12.0")
set(Rime_dependencies
        log # glog links to android log
        "${PREBUILT_DIR}/glog/${ANDROID_ABI}/lib/libglog.a"
        "${PREBUILT_DIR}/leveldb/${ANDROID_ABI}/lib/libleveldb.a"
        "${PREBUILT_DIR}/lua/${ANDROID_ABI}/lib/liblua_static.a"
        "${PREBUILT_DIR}/marisa/${ANDROID_ABI}/lib/libmarisa.a"
        "${PREBUILT_DIR}/opencc/${ANDROID_ABI}/lib/libopencc.a"
        "${PREBUILT_DIR}/yaml-cpp/${ANDROID_ABI}/lib/libyaml-cpp.a"
        )

add_library(Rime_static STATIC IMPORTED)
set_target_properties(Rime_static PROPERTIES
        IMPORTED_LOCATION "${PREBUILT_DIR}/librime/${ANDROID_ABI}/lib/librime.a"
        INTERFACE_INCLUDE_DIRECTORIES "${PREBUILT_DIR}/librime/${ANDROID_ABI}/include"
        INTERFACE_LINK_LIBRARIES "${Rime_dependencies}"
        )

# https://github.com/rime/librime/blob/1.9.0/src/rime_api.h#L663
# https://stackoverflow.com/questions/805555/ld-linker-question-the-whole-archive-option
# https://cmake.org/cmake/help/latest/manual/cmake-generator-expressions.7.html#link-features
set(RIME_TARGET $<LINK_LIBRARY:WHOLE_ARCHIVE,Rime_static>)
set(RIME_DATA_DIR "${CMAKE_INSTALL_DATADIR}/rime-data")
add_subdirectory(fcitx5-rime)

# Eric输入法：默认方案改为雾凇拼音（rime-ice 子模块），不再打包朙月拼音和笔画
install(FILES
        "default.yaml"
        "rime-essay/essay.txt"
        "rime-prelude/key_bindings.yaml"
        "rime-prelude/punctuation.yaml"
        "rime-prelude/symbols.yaml"
        "rime-ice/rime_ice.schema.yaml"
        "rime-ice/rime_ice.dict.yaml"
        "rime-ice/melt_eng.schema.yaml"
        "rime-ice/melt_eng.dict.yaml"
        "rime-ice/radical_pinyin.schema.yaml"
        "rime-ice/radical_pinyin.dict.yaml"
        "rime-ice/symbols_v.yaml"
        "rime-ice/symbols_caps_v.yaml"
        "rime-ice/custom_phrase.txt"
        # v0.2：9 键方案、日语假名方案
        "rime-ice/t9.schema.yaml"
        "eric/custom_phrase_t9.txt"
        "eric/jp_kana.schema.yaml"
        "eric/jp_kana.dict.yaml"
        DESTINATION "${FCITX_INSTALL_DATADIR}/rime-data"
        COMPONENT prebuilt-assets
        )
install(FILES
        "eric/eric_katakana.lua"
        # v0.3：最近选过的候选排第一
        "eric/eric_recent.lua"
        "eric/eric_phrase.lua"
        "eric/eric_t9tail.lua"
        # v1.1：9 键拼音点选 / 撤销、首个候选和拼音栏一致
        "eric/eric_t9edit.lua"
        "eric/eric_t9order.lua"
        # v1.3：完全匹配的候选排在模糊音 / 纠错 / 补全前面
        "eric/eric_exact.lua"
        DESTINATION "${FCITX_INSTALL_DATADIR}/rime-data/lua"
        COMPONENT prebuilt-assets
        )
# v1.2：中文词库用 scripts/eric_filter_dicts.py 筛掉生僻词后的版本（eric/cn_dicts），代替雾凇原版
install(DIRECTORY
        "eric/cn_dicts"
        "rime-ice/en_dicts"
        "rime-ice/lua"
        DESTINATION "${FCITX_INSTALL_DATADIR}/rime-data"
        COMPONENT prebuilt-assets
        )
# 雾凇的 emoji 等 OpenCC 配置放进 usr/share/opencc。
# rime-data/opencc 是指向 usr/share/opencc 的软链接，同步数据时会先删掉这个路径再建链接，
# 如果装在 rime-data/opencc 下会被整个删掉（v0.1 的 emoji 候选因此不生效）。
install(DIRECTORY
        "rime-ice/opencc/"
        DESTINATION "${FCITX_INSTALL_DATADIR}/opencc"
        COMPONENT prebuilt-assets
        )
