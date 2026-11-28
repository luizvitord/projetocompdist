-- Grade de horários das ofertas (turma + disciplina + professor) e calendário escolar.

CREATE TABLE horario_aula (
    id                   BIGSERIAL    PRIMARY KEY,
    -- Retirar a oferta da turma (ou excluir a turma) remove os horários dela
    turma_disciplina_id  BIGINT       NOT NULL REFERENCES turma_disciplina (id) ON DELETE CASCADE,
    dia_semana           VARCHAR(10)  NOT NULL,
    hora_inicio          TIME         NOT NULL,
    hora_fim             TIME         NOT NULL,
    -- Opcional; comparada sem diferenciar maiúsculas nem espaços nas pontas
    sala                 VARCHAR(30),
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_horario_aula_dia CHECK (dia_semana IN ('SEGUNDA', 'TERCA', 'QUARTA', 'QUINTA', 'SEXTA', 'SABADO')),
    -- Encostar (uma aula termina às 08:00 e a outra começa às 08:00) não é conflito
    CONSTRAINT ck_horario_aula_intervalo CHECK (hora_fim > hora_inicio),
    CONSTRAINT ck_horario_aula_sala CHECK (sala IS NULL OR btrim(sala) <> '')
);

-- Grade da turma e agenda do professor (pela oferta) e conflitos de sala, sempre por dia
CREATE INDEX idx_horario_aula_oferta ON horario_aula (turma_disciplina_id, dia_semana);
CREATE INDEX idx_horario_aula_sala ON horario_aula (lower(btrim(sala)), dia_semana) WHERE sala IS NOT NULL;

CREATE TABLE evento_calendario (
    id           BIGSERIAL     PRIMARY KEY,
    titulo       VARCHAR(150)  NOT NULL,
    descricao    VARCHAR(1000),
    tipo         VARCHAR(20)   NOT NULL,
    data_inicio  DATE          NOT NULL,
    data_fim     DATE          NOT NULL,
    -- Nulo: evento da escola inteira. Excluir a turma remove os eventos só dela
    turma_id     BIGINT        REFERENCES turma (id) ON DELETE CASCADE,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT ck_evento_calendario_tipo CHECK (tipo IN ('FERIADO', 'RECESSO', 'REUNIAO', 'EVENTO',
        'INICIO_BIMESTRE', 'FIM_BIMESTRE')),
    CONSTRAINT ck_evento_calendario_periodo CHECK (data_fim >= data_inicio)
);

-- Consulta por período (eventos que cruzam [inicio, fim]) e por turma
CREATE INDEX idx_evento_calendario_periodo ON evento_calendario (data_inicio, data_fim);
CREATE INDEX idx_evento_calendario_turma ON evento_calendario (turma_id) WHERE turma_id IS NOT NULL;
