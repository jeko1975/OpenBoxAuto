# Ricevitore AirPlay (duplicazione dello schermo di iPhone e iPad): tutto compilato qui dentro libairplay.so, nell'APK.
# Provenienza, versioni, modifiche e licenze dei pezzi di altri: README.md di questa cartella.
cmake_minimum_required(VERSION 3.22.1)

# Sempre ottimizzato, anche nell'APK di debug: senza NDEBUG gli assert di UxPlay chiuderebbero il processo su dati strani.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
project(airplay C)

# ---- OpenSSL: solo libcrypto e solo i file usati (openssl/sources.txt). Il sorgente ufficiale si scarica una volta, con
# lo sha256 controllato; gli header che il suo Configure genererebbe (vuole perl) sono gia' in openssl/gen.
set(OPENSSL_VERSION 3.5.10)
set(OPENSSL_SHA256 809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03)
set(OPENSSL_CACHE ${CMAKE_SOURCE_DIR}/../../../.cxx/openssl)
set(OPENSSL_DIR ${OPENSSL_CACHE}/openssl-${OPENSSL_VERSION})
file(LOCK ${OPENSSL_CACHE}/lock TIMEOUT 600) # le architetture si configurano insieme
if (NOT EXISTS ${OPENSSL_CACHE}/${OPENSSL_VERSION}.ok)
    set(tarball ${OPENSSL_CACHE}/openssl-${OPENSSL_VERSION}.tar.gz)
    file(DOWNLOAD https://github.com/openssl/openssl/releases/download/openssl-${OPENSSL_VERSION}/openssl-${OPENSSL_VERSION}.tar.gz
        ${tarball} EXPECTED_HASH SHA256=${OPENSSL_SHA256} TLS_VERIFY ON)
    file(ARCHIVE_EXTRACT INPUT ${tarball} DESTINATION ${OPENSSL_CACHE}
        PATTERNS openssl-${OPENSSL_VERSION}/crypto/* openssl-${OPENSSL_VERSION}/include/* openssl-${OPENSSL_VERSION}/providers/* openssl-${OPENSSL_VERSION}/ssl/*)
    file(WRITE ${OPENSSL_CACHE}/${OPENSSL_VERSION}.ok "")
endif ()
file(LOCK ${OPENSSL_CACHE}/lock RELEASE)

file(STRINGS openssl/sources.txt names)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS openssl/sources.txt)
foreach (name IN LISTS names)
    if (EXISTS ${CMAKE_SOURCE_DIR}/openssl/gen/${name})
        list(APPEND crypto_sources ${CMAKE_SOURCE_DIR}/openssl/gen/${name})
    else ()
        list(APPEND crypto_sources ${OPENSSL_DIR}/${name})
    endif ()
endforeach ()
add_library(crypto STATIC ${crypto_sources})
set(gen ${CMAKE_SOURCE_DIR}/openssl/gen)
target_include_directories(crypto
    PUBLIC ${gen}/include ${OPENSSL_DIR}/include
    PRIVATE ${gen} ${gen}/crypto ${gen}/providers/common/include ${OPENSSL_DIR} ${OPENSSL_DIR}/crypto
        ${OPENSSL_DIR}/providers/common/include ${OPENSSL_DIR}/providers/implementations/include ${OPENSSL_DIR}/providers/fips/include)
target_compile_definitions(crypto PRIVATE OPENSSL_BUILDING_OPENSSL OPENSSL_PIC NDEBUG
    OPENSSLDIR="/nowhere" ENGINESDIR="/nowhere" MODULESDIR="/nowhere")
target_compile_options(crypto PRIVATE -w)

# ---- libplist: solo il C
file(GLOB plist_sources libplist/src/*.c libplist/libcnary/*.c)
add_library(plist STATIC ${plist_sources})
target_include_directories(plist PUBLIC libplist/include PRIVATE libplist/src libplist/libcnary/include)
target_compile_definitions(plist PRIVATE _GNU_SOURCE HAVE_STRNDUP PACKAGE_VERSION="2.6.0")
target_compile_options(plist PRIVATE -w)

# ---- UxPlay e il ponte con Kotlin
file(GLOB uxplay_sources uxplay/*.c uxplay/llhttp/*.c uxplay/playfair/*.c)
set_source_files_properties(${uxplay_sources} PROPERTIES COMPILE_OPTIONS -w)
add_library(airplay SHARED ${uxplay_sources} airplay_dnssd.c airplay_jni.c)
target_include_directories(airplay PRIVATE uxplay uxplay/llhttp uxplay/playfair)
target_compile_definitions(airplay PRIVATE PLIST_210 TARGET_RT_LITTLE_ENDIAN=1)
target_compile_options(airplay PRIVATE -Wall -Wno-unused-function)

foreach (t crypto plist airplay)
    target_compile_options(${t} PRIVATE -Os -ffunction-sections -fdata-sections -fvisibility=hidden)
endforeach ()
# Pagine da 16 KB: le vogliono i telefoni con Android 15 e successivi.
target_link_options(airplay PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
target_link_libraries(airplay PRIVATE plist crypto log)
