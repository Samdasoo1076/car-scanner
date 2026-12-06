#!/usr/bin/env python3
"""Sequential Android APK build for Car Scanner (pure Android SDK + Kotlin, no Gradle).

The Gradle project is the reference for application metadata; this builder produces the same
debug APK without Gradle so the app can be verified in a constrained environment (and in CI).
It supports Kotlin/JVM sources and ordinary Android resources, with no AARs, JNI or annotation
processing.
"""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / 'build' / 'apk'
DIST = ROOT / 'dist'
TOOLS = ROOT / '.tools'
# Jars the app links against that are not on Maven Central in a usable form (see libs/README.md).
LIBS = ROOT / 'libs'
CACHE = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'
JDK = Path(os.environ.get('JAVA_HOME') or next(TOOLS.glob('jdk-*/bin/java')).parent.parent)
SDK = Path(os.environ.get('ANDROID_HOME', str(TOOLS / 'android-sdk')))
ENV = dict(os.environ, JAVA_HOME=str(JDK), JAVA_OPTS='-Xmx128m',
           PATH=str(JDK / 'bin') + os.pathsep + os.environ.get('PATH', ''))


def run(args, capture=False):
    result = subprocess.run([str(x) for x in args], cwd=ROOT, env=ENV, check=True,
                            stdout=subprocess.PIPE if capture else None,
                            stderr=subprocess.STDOUT if capture else None)
    if capture:
        return result.stdout.decode('utf-8', errors='replace')


def artifact(group, name, version):
    filename = '{}-{}.jar'.format(name, version)
    cached = list((CACHE / group / name / version).glob('*/' + filename))
    if cached:
        return cached[0]
    local = TOOLS / 'cli-libs' / filename
    if not local.exists():
        local.parent.mkdir(parents=True, exist_ok=True)
        url = 'https://repo.maven.apache.org/maven2/{}/{}/{}/{}'.format(group.replace('.', '/'), name, version, filename)
        print('Downloading ' + filename, flush=True)
        partial = local.with_suffix('.part')
        urllib.request.urlretrieve(url, str(partial))
        partial.replace(local)
    return local


def classpath(paths):
    return os.pathsep.join(str(p) for p in paths)


def add_java_resources(apk, jars):
    existing = set(apk.namelist())

    def add(name, data):
        if name in existing:
            if apk.read(name) != data:
                raise RuntimeError('Conflicting Java resource: ' + name)
            return
        apk.writestr(name, data)
        existing.add(name)

    for jar in jars:
        with zipfile.ZipFile(str(jar)) as source:
            for name in source.namelist():
                if name.endswith('/') or name.endswith('.class') or name == 'META-INF/MANIFEST.MF':
                    continue
                if re.fullmatch(r'META-INF/[^/]+\.(?:SF|RSA|DSA|EC)', name, re.IGNORECASE):
                    continue
                add(name, source.read(name))
    resources = ROOT / 'app/src/main/resources'
    if resources.exists():
        for path in resources.rglob('*'):
            if path.is_file():
                add(path.relative_to(resources).as_posix(), path.read_bytes())


def main():
    metadata = (ROOT / 'app/build.gradle.kts').read_text()

    def value(name):
        return re.search(r'\b' + name + r'\s*=\s*(?:"([^"]+)"|(\d+))', metadata).group(0).split('=', 1)[1].strip().strip('"')

    app_id, version, version_code = value('applicationId'), value('versionName'), value('versionCode')
    min_sdk, target_sdk, compile_sdk = value('minSdk'), value('targetSdk'), value('compileSdk')
    kotlin = re.search(r'id\("org.jetbrains.kotlin.android"\) version "([^"]+)"', (ROOT / 'build.gradle.kts').read_text()).group(1)
    if kotlin != '2.0.21' or compile_sdk != '35':
        raise RuntimeError('Use ./gradlew for a different compiler or Android SDK.')
    dependencies = [line for line in metadata.splitlines()
                    if re.match(r'\s*(?:implementation|api|compileOnly|runtimeOnly)\s*\(', line)]
    if any('files(' not in line for line in dependencies):
        raise RuntimeError('Application dependencies require the Gradle builder (./gradlew).')

    # Local jars under libs/ are linked in below (compile classpath, unit tests and DEX input).
    local_jars = sorted(LIBS.glob('*.jar'))
    for jar in local_jars:
        print('Linking local jar: ' + jar.name, flush=True)

    if BUILD.exists():
        shutil.rmtree(BUILD)
    BUILD.mkdir(parents=True)
    DIST.mkdir(exist_ok=True)

    java = JDK / 'bin/java'
    android = SDK / 'platforms' / ('android-' + compile_sdk) / 'android.jar'
    tools = SDK / 'build-tools/35.0.0'
    stdlib = artifact('org.jetbrains.kotlin', 'kotlin-stdlib', kotlin)
    annotations = artifact('org.jetbrains', 'annotations', '13.0')
    compiler = [artifact('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', kotlin), stdlib,
                artifact('org.jetbrains.kotlin', 'kotlin-script-runtime', kotlin),
                artifact('org.jetbrains.kotlin', 'kotlin-reflect', '1.6.10'),
                artifact('org.jetbrains.kotlin', 'kotlin-daemon-embeddable', kotlin),
                artifact('org.jetbrains.intellij.deps', 'trove4j', '1.0.20200330'),
                artifact('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.6.4'), annotations]

    def compile_kotlin(sources, destination, dependencies, module, friend=None):
        destination.mkdir(parents=True)
        run([java, '-Xmx' + os.environ.get('KOTLIN_HEAP', '512m'), '-XX:ReservedCodeCacheSize=96m',
             '-cp', classpath(compiler), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
             '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-module-name', module,
             '-classpath', classpath(dependencies), '-d', destination]
            + (['-Xfriend-paths=' + str(friend)] if friend else []) + sorted(sources))

    print('1/6 Compile Android resources', flush=True)
    ET.register_namespace('android', 'http://schemas.android.com/apk/res/android')
    manifest = ET.parse(str(ROOT / 'app/src/main/AndroidManifest.xml'))
    manifest.getroot().set('package', app_id)
    manifest.getroot().find('application').set('{http://schemas.android.com/apk/res/android}debuggable', 'true')
    manifest_path = BUILD / 'AndroidManifest.xml'
    manifest.write(str(manifest_path), encoding='utf-8', xml_declaration=True)
    resources = BUILD / 'resources.zip'
    unsigned = BUILD / 'unsigned.apk'
    generated = BUILD / 'generated'
    resource_classes = BUILD / 'resource-classes'
    run([tools / 'aapt2', 'compile', '--dir', ROOT / 'app/src/main/res', '-o', resources])
    run([tools / 'aapt2', 'link', '-I', android, '--manifest', manifest_path,
         '--min-sdk-version', min_sdk, '--target-sdk-version', target_sdk,
         '--version-code', version_code, '--version-name', version,
         '--java', generated, '-0', 'arsc', '-o', unsigned, resources])
    run([JDK / 'bin/javac', '-J-Xmx64m', '--release', '8', '-d', resource_classes] + sorted(generated.rglob('R.java')))

    print('2/6 Compile application', flush=True)
    classes = BUILD / 'classes'
    compile_kotlin(list((ROOT / 'app/src/main/java').rglob('*.kt')), classes,
                   [android, stdlib, annotations, resource_classes] + local_jars, 'carscanner')
    app_jar = BUILD / 'app.jar'
    with zipfile.ZipFile(str(app_jar), 'w', zipfile.ZIP_DEFLATED) as archive:
        for directory in (classes, resource_classes):
            for path in directory.rglob('*'):
                if path.is_file():
                    archive.write(str(path), str(path.relative_to(directory)))

    if os.environ.get('BUILD_TESTS', '1') == '1':
        print('3/6 Compile and run unit tests', flush=True)
        junit = artifact('junit', 'junit', '4.13.2')
        hamcrest = artifact('org.hamcrest', 'hamcrest-core', '1.3')
        tests = BUILD / 'tests'
        test_sources = list((ROOT / 'app/src/test/java').rglob('*.kt'))
        compile_kotlin(test_sources, tests,
                       [android, classes, resource_classes, stdlib, annotations, junit, hamcrest]
                       + local_jars,
                       'carscanner_tests', friend=classes)
        test_classes = []
        for path in tests.rglob('*Test.class'):
            name = str(path.relative_to(tests))[:-len('.class')].replace(os.sep, '.')
            if '$' not in name:
                test_classes.append(name)
        if not test_classes:
            raise RuntimeError('No test classes found')
        result = run([java, '-Xmx256m', '-cp',
                      classpath([tests, classes, resource_classes, stdlib, junit, hamcrest] + local_jars),
                      'org.junit.runner.JUnitCore'] + sorted(test_classes), capture=True)
        (BUILD / 'unit-tests.txt').write_text(result)
        print(result, flush=True)
        if 'OK (' not in result or 'FAILURES' in result:
            raise RuntimeError('Unit tests failed')

    print('4/6 Convert application to DEX', flush=True)
    dex = BUILD / 'dex.zip'
    run([java, '-Xmx' + os.environ.get('DEX_HEAP', '512m'), '-XX:ReservedCodeCacheSize=96m',
         '-cp', tools / 'lib/d8.jar', 'com.android.tools.r8.D8', '--release', '--min-api', min_sdk,
         '--lib', android, '--output', dex, app_jar, stdlib, annotations] + local_jars)
    with zipfile.ZipFile(str(unsigned), 'a', zipfile.ZIP_DEFLATED) as apk, zipfile.ZipFile(str(dex)) as converted:
        for name in converted.namelist():
            if re.fullmatch(r'classes\d*\.dex', name):
                apk.writestr(name, converted.read(name))
        add_java_resources(apk, [app_jar, stdlib, annotations])

    print('5/6 Align and sign APK', flush=True)
    aligned = BUILD / 'aligned.apk'
    run([tools / 'zipalign', '-f', '4', unsigned, aligned])
    if os.environ.get('UNSIGNED_APK') == '1':
        shutil.copyfile(aligned, DIST / 'app-debug-unsigned.apk')
        print('Created unsigned artifact: ' + str(DIST / 'app-debug-unsigned.apk'), flush=True)
        return

    key = ROOT / 'keystore' / 'debug.keystore'
    if not key.exists():
        key.parent.mkdir(parents=True, exist_ok=True)
        run([JDK / 'bin/keytool', '-genkeypair', '-noprompt', '-storetype', 'JKS',
             '-keystore', key, '-storepass', 'android', '-alias', 'androiddebugkey',
             '-keypass', 'android', '-dname', 'CN=Android Debug,O=Android,C=US',
             '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000'])
        key.chmod(0o600)
    output = DIST / 'app-debug.apk'
    run([tools / 'apksigner', 'sign', '--ks', key, '--ks-key-alias', 'androiddebugkey',
         '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--out', output, aligned])

    print('6/6 Verify APK', flush=True)
    signature = run([tools / 'apksigner', 'verify', '--verbose', output], capture=True)
    alignment = run([tools / 'zipalign', '-c', '4', output], capture=True)
    package_info = run([tools / 'aapt', 'dump', 'badging', output], capture=True)
    (BUILD / 'apk-verification.txt').write_text(signature + '\n' + alignment + '\n' + package_info)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (DIST / 'SHA256SUMS').write_text(digest + '  ' + output.name + '\n')
    print(signature, flush=True)
    print('Created {} ({} bytes)'.format(output, output.stat().st_size), flush=True)


if __name__ == '__main__':
    main()
