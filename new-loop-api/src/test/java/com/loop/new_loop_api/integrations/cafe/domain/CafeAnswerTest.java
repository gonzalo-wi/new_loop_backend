package com.loop.new_loop_api.integrations.cafe.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CafeAnswerTest {

    @Test
    void shouldReadTheRemitoNumbersOfASuccessfulAnswer() {
        var body = "{\"success\":true,\"data\":{\"formulario\":\"R060\",\"nroremito\":45744}}";

        var answer = CafeAnswer.from(200, body);

        assertThat(answer.success()).isTrue();
        assertThat(answer.httpStatus()).isEqualTo(200);
        assertThat(answer.formulario()).isEqualTo("R060");
        assertThat(answer.nroRemito()).isEqualTo(45744L);
        assertThat(answer.message()).isEqualTo(body);
        assertThat(answer.isConflict()).isFalse();
    }

    @Test
    void shouldSucceedWithoutRemitoNumbers() {
        var answer = CafeAnswer.from(200, "{\"success\":true,\"data\":{\"idcontrol\":13374}}");

        assertThat(answer.success()).isTrue();
        assertThat(answer.formulario()).isNull();
        assertThat(answer.nroRemito()).isNull();
    }

    @Test
    void shouldFailWhenASuccessfulStatusSaysSuccessFalse() {
        var answer = CafeAnswer.from(200, "{\"success\":false,\"message\":\"No se pudo grabar\"}");

        assertThat(answer.success()).isFalse();
        assertThat(answer.message()).isEqualTo("No se pudo grabar");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"<html>Laravel</html>", "{\"data\":{}}", "{\"success\":\"true\"}", "[]", "{\"success\":"})
    void shouldFailWhenASuccessfulStatusHasNoReadableSuccess(String body) {
        var answer = CafeAnswer.from(200, body);

        assertThat(answer.success()).isFalse();
        assertThat(answer.httpStatus()).isEqualTo(200);
        assertThat(answer.message()).isEqualTo(body == null ? "" : body);
    }

    @ParameterizedTest
    @CsvSource({"409, true", "422, false", "500, false"})
    void shouldFailOnAnErrorStatusKeepingCafesMessage(int status, boolean conflict) {
        var answer = CafeAnswer.from(status, "{\"success\":false,\"message\":\"No se encontraron repartos\"}");

        assertThat(answer.success()).isFalse();
        assertThat(answer.httpStatus()).isEqualTo(status);
        assertThat(answer.message()).isEqualTo("No se encontraron repartos");
        assertThat(answer.isConflict()).isEqualTo(conflict);
    }

    @Test
    void shouldAppendEveryValidationErrorToTheMessage() {
        var answer = CafeAnswer.from(422, """
                {"success":false,"message":"Datos de la salida inválidos.",
                 "errors":{"idReparto":["El reparto 199 no existe."],
                           "products.0.total":["Debe ser entero.","Debe ser mayor a 0."]}}
                """);

        assertThat(answer.message()).isEqualTo("Datos de la salida inválidos. idReparto: El reparto 199 no existe.; "
                + "products.0.total: Debe ser entero., Debe ser mayor a 0.");
    }

    @Test
    void shouldNeverSucceedOnAnErrorStatus() {
        assertThat(CafeAnswer.from(500, "{\"success\":true}").success()).isFalse();
    }

    @Test
    void shouldDescribeTheCauseWhenThereIsNoAnswer() {
        var answer = CafeAnswer.noAnswer(new IllegalStateException("Read timed out"));

        assertThat(answer.success()).isFalse();
        assertThat(answer.httpStatus()).isNull();
        assertThat(answer.message()).isEqualTo("IllegalStateException: Read timed out");
        assertThat(answer.isConflict()).isFalse();
    }

    @Test
    void shouldAppendTheErrorsWhenTheyComeAsAList() {
        var answer = CafeAnswer.from(422,
                "{\"success\":false,\"message\":\"Inválido.\",\"errors\":[\"Falta idReparto\",{\"field\":\"date\"}]}");

        assertThat(answer.message()).isEqualTo("Inválido. Falta idReparto; {\"field\":\"date\"}");
    }
}
