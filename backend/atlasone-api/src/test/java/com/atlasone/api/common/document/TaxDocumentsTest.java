package com.atlasone.api.common.document;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaxDocumentsTest {

    @Nested
    class NormalizacaoDeCpf {

        @Test
        void removeSomenteAMascara() {
            assertThat(TaxDocuments.normalizeCpf("529.982.247-25")).isEqualTo("52998224725");
            assertThat(TaxDocuments.normalizeCpf(" 529 982 247 25 ")).isEqualTo("52998224725");
        }

        @Test
        void naoRemoveOutrosCaracteres() {
            assertThat(TaxDocuments.normalizeCpf("529a982")).isEqualTo("529a982");
        }
    }

    @Nested
    class NormalizacaoDeCnpj {

        @Test
        void mantemLetrasEmMaiusculas() {
            assertThat(TaxDocuments.normalizeCnpj("12.abc.345/01de-35")).isEqualTo("12ABC34501DE35");
        }

        @Test
        void cnpjNumericoContinuaIgualAoFormatoAntigo() {
            assertThat(TaxDocuments.normalizeCnpj("11.222.333/0001-81")).isEqualTo("11222333000181");
        }
    }

    @Nested
    class ValidacaoDeCpf {

        @Test
        void aceitaCpfValido() {
            assertThat(TaxDocuments.isValidCpf("52998224725")).isTrue();
            assertThat(TaxDocuments.isValidCpf("12345678909")).isTrue();
        }

        @Test
        void recusaDigitoVerificadorErrado() {
            assertThat(TaxDocuments.isValidCpf("52998224726")).isFalse();
        }

        @Test
        void recusaSequenciaRepetida() {
            assertThat(TaxDocuments.isValidCpf("11111111111")).isFalse();
        }

        @Test
        void recusaFormatoErrado() {
            assertThat(TaxDocuments.hasCpfFormat("5299822472")).isFalse();
            assertThat(TaxDocuments.hasCpfFormat("5299822472A")).isFalse();
        }
    }

    @Nested
    class ValidacaoDeCnpj {

        @Test
        void aceitaCnpjNumerico() {
            assertThat(TaxDocuments.isValidCnpj("11222333000181")).isTrue();
        }

        @Test
        void aceitaCnpjAlfanumericoDoExemploOficial() {
            // Exemplo publicado pela Receita Federal para o CNPJ alfanumérico.
            assertThat(TaxDocuments.isValidCnpj("12ABC34501DE35")).isTrue();
        }

        @Test
        void recusaDigitoVerificadorErrado() {
            assertThat(TaxDocuments.isValidCnpj("12ABC34501DE36")).isFalse();
            assertThat(TaxDocuments.isValidCnpj("11222333000182")).isFalse();
        }

        @Test
        void digitosVerificadoresDevemSerNumericos() {
            assertThat(TaxDocuments.hasCnpjFormat("12ABC34501DEAB")).isFalse();
        }

        @Test
        void recusaMinusculasSemNormalizar() {
            assertThat(TaxDocuments.hasCnpjFormat("12abc34501de35")).isFalse();
        }

        @Test
        void recusaSequenciaRepetida() {
            assertThat(TaxDocuments.isValidCnpj("00000000000000")).isFalse();
        }
    }

    @Nested
    class Parse {

        @Test
        void identificaOTipo() {
            assertThat(TaxDocuments.parse("529.982.247-25").type()).isEqualTo(TaxDocuments.Type.CPF);
            assertThat(TaxDocuments.parse("12.ABC.345/01DE-35").type()).isEqualTo(TaxDocuments.Type.CNPJ);
            assertThat(TaxDocuments.parse("11.222.333/0001-81").value()).isEqualTo("11222333000181");
        }

        @Test
        void vazioRetornaNulo() {
            assertThat(TaxDocuments.parse("  ")).isNull();
            assertThat(TaxDocuments.normalize(null)).isNull();
        }

        @Test
        void mensagensEspecificas() {
            assertThatThrownBy(() -> TaxDocuments.parse("529.982.247-26")).hasMessageContaining("CPF inválido");
            assertThatThrownBy(() -> TaxDocuments.parse("12.ABC.345/01DE-34")).hasMessageContaining("CNPJ inválido");
            assertThatThrownBy(() -> TaxDocuments.parse("123")).hasMessageContaining("Documento inválido");
        }

        @Test
        void caracteresDesconhecidosNaoSaoDescartados() {
            assertThatThrownBy(() -> TaxDocuments.parse("529#982#247#25"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
