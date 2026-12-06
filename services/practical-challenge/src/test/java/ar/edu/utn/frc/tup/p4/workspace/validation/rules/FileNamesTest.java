package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Path classification used to decide which template files are read and how. */
class FileNamesTest {

    @Test
    void splitsAPathIntoItsNameAndFolder() {
        assertEquals("pom.xml", FileNames.nameOf("a/b/pom.xml"));
        assertEquals("pom.xml", FileNames.nameOf("pom.xml"));
        assertEquals("a/b", FileNames.folderOf("a/b/pom.xml"));
        assertEquals("", FileNames.folderOf("pom.xml"));
    }

    @Test
    void takesTheLowerCaseExtensionAndNoneForDotFilesOrNamesWithoutDot() {
        assertEquals("java", FileNames.extensionOf("src/Main.JAVA"));
        assertEquals("gz", FileNames.extensionOf("a/archive.tar.gz"));
        assertEquals("", FileNames.extensionOf(".gitignore"));
        assertEquals("", FileNames.extensionOf("a/.env"));
        assertEquals("", FileNames.extensionOf("Makefile"));
    }

    @Test
    void recognisesXmlDescriptorsCaseInsensitively() {
        assertTrue(FileNames.isXmlDescriptor("pom.xml"));
        assertTrue(FileNames.isXmlDescriptor("a/POM.XML"));
        assertTrue(FileNames.isXmlDescriptor("api/Api.csproj"));
        assertTrue(FileNames.isXmlDescriptor("NuGet.Config"));
        assertTrue(FileNames.isXmlDescriptor("Directory.Build.props"));
        assertTrue(FileNames.isXmlDescriptor("Directory.Build.targets"));
        assertFalse(FileNames.isXmlDescriptor("Directory.Build.txt"));
        assertFalse(FileNames.isXmlDescriptor("Other.props"));
        assertFalse(FileNames.isXmlDescriptor("settings.xml"));
    }

    @Test
    void recognisesJsonDescriptorsAndTheLenientJsonSubset() {
        assertTrue(FileNames.isJsonDescriptor("package.json"));
        assertTrue(FileNames.isJsonDescriptor("web/Global.json"));
        assertTrue(FileNames.isJsonDescriptor("angular.json"));
        assertTrue(FileNames.isJsonDescriptor("tsconfig.app.json"));
        assertFalse(FileNames.isJsonDescriptor("data.json"));
        assertTrue(FileNames.isLenientJson("angular.json"));
        assertTrue(FileNames.isLenientJson("a/tsconfig.json"));
        assertFalse(FileNames.isLenientJson("tsconfig.txt"));
        assertFalse(FileNames.isLenientJson("package.json"));
    }

    @Test
    void recognisesYamlAndSolutionDescriptors() {
        assertTrue(FileNames.isYamlDescriptor("grading.yml"));
        assertTrue(FileNames.isYamlDescriptor("tests/GRADING.YML"));
        assertFalse(FileNames.isYamlDescriptor("grading.yaml"));
        assertTrue(FileNames.isDescriptor("App.sln"));
        assertTrue(FileNames.isDescriptor("pom.xml"));
        assertTrue(FileNames.isDescriptor("package.json"));
        assertTrue(FileNames.isDescriptor("grading.yml"));
        assertFalse(FileNames.isDescriptor("Main.java"));
        assertFalse(FileNames.isDescriptor("notes.sln.txt"));
    }

    @Test
    void treatsRealEnvFilesAsEnvAndTheirTemplatesAsNot() {
        assertTrue(FileNames.isEnvFile(".env"));
        assertTrue(FileNames.isEnvFile("api/.ENV"));
        assertTrue(FileNames.isEnvFile(".env.local"));
        assertTrue(FileNames.isEnvFile(".env.production"));
        assertFalse(FileNames.isEnvFile(".env.example"));
        assertFalse(FileNames.isEnvFile(".env.sample"));
        assertFalse(FileNames.isEnvFile(".env.template"));
        assertFalse(FileNames.isEnvFile(".env.dist"));
        assertFalse(FileNames.isEnvFile(".env.defaults"));
        assertFalse(FileNames.isEnvFile("env"));
        assertFalse(FileNames.isEnvFile("config.env"));
    }

    @Test
    void recognisesSecretFilesByNameOrExtension() {
        assertTrue(FileNames.isSecretFile(".npmrc"));
        assertTrue(FileNames.isSecretFile("home/.ssh/ID_RSA"));
        assertTrue(FileNames.isSecretFile("appsettings.secrets.json"));
        assertTrue(FileNames.isSecretFile("certs/server.pem"));
        assertTrue(FileNames.isSecretFile("store.JKS"));
        assertFalse(FileNames.isSecretFile("README.md"));
        assertFalse(FileNames.isSecretFile("keyboard.txt"));
    }

    @Test
    void classifiesBinaryAndTextExtensions() {
        assertTrue(FileNames.hasBinaryExtension("img/logo.PNG"));
        assertTrue(FileNames.hasBinaryExtension("lib/app.jar"));
        assertFalse(FileNames.hasBinaryExtension("src/Main.java"));
        assertFalse(FileNames.hasBinaryExtension("Makefile"));
        assertTrue(FileNames.hasTextExtension("src/Main.java"));
        assertTrue(FileNames.hasTextExtension("conf/app.TOML"));
        assertFalse(FileNames.hasTextExtension("img/logo.png"));
        assertFalse(FileNames.hasTextExtension("Makefile"));
    }
}
