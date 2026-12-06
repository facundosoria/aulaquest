package ar.edu.utn.frc.tup.p4.engine.feedback;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompileMessageTranslatorTest {

    private final CompileMessageTranslator translator = new CompileMessageTranslator(FeedbackMessages.forStudent());

    @Test
    void translatesTheCommonSyntaxMistakes() {
        assertEquals("falta un punto y coma ';'", translator.translate("';' expected"));
        assertEquals("falta cerrar un paréntesis ')'", translator.translate("')' expected"));
        assertEquals("el archivo terminó antes de cerrar un bloque; probablemente falta una llave '}'",
                translator.translate("reached end of file while parsing"));
        assertEquals("falta un return al final del método",
                translator.translate("missing return statement"));
        assertEquals("falta cerrar unas comillas de un texto",
                translator.translate("unclosed string literal"));
    }

    @Test
    void translatesTheCommonTypeAndNameMistakes() {
        assertEquals("tipos incompatibles: String no se puede convertir a int",
                translator.translate("incompatible types: String cannot be converted to int"));
        assertEquals("podés perder información al convertir de double a int; usá un cast explícito si es a propósito",
                translator.translate("incompatible types: possible lossy conversion from double to int"));
        assertEquals("la variable 'x' puede no estar inicializada",
                translator.translate("variable x might not have been initialized"));
        assertEquals("no se encuentra el método 'suma'; revisá cómo lo escribiste y si falta un import",
                translator.translate("cannot find symbol (symbol:   method suma(int))"));
    }

    @Test
    void anUnknownMessageKeepsTheCompilersTextBehindAPrefix() {
        assertEquals("error del compilador: something new", translator.translate("something new"));
        assertEquals("el compilador no pudo procesar esta parte del código", translator.translate(" "));
    }
}
