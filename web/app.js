import { api } from './api.js';
import { createStore } from './store.js';
import {
    ApplySchemaCommand,
    CommandInvoker,
    CreateProcessCommand,
    ReloadSchemaCommand,
    SendEventCommand
} from './commands.js';

const ui = {
    stateId: document.getElementById('state-id'),
    factSchema: document.getElementById('fact-schema'),
    factVersion: document.getElementById('fact-version'),
    factSteps: document.getElementById('fact-steps'),
    events: document.getElementById('events'),
    eventsEmpty: document.getElementById('events-empty'),
    history: document.getElementById('history'),
    historyEmpty: document.getElementById('history-empty'),
    notice: document.getElementById('notice'),
    form: document.getElementById('event-form'),
    input: document.getElementById('event-input'),
    sendButton: document.querySelector('#event-form button'),
    btnNew: document.getElementById('btn-new'),
    btnReload: document.getElementById('btn-reload'),
    btnCustom: document.getElementById('btn-custom'),
    customPanel: document.getElementById('custom-panel'),
    schemaText: document.getElementById('schema-text'),
    schemaFile: document.getElementById('schema-file'),
    schemaFileName: document.getElementById('schema-file-name'),
    schemaError: document.getElementById('schema-error'),
    btnApplySchema: document.getElementById('btn-apply-schema'),
    btnCancelSchema: document.getElementById('btn-cancel-schema')
};

const store = createStore({
    process: null,
    history: [],
    schemaFileName: '',
    busy: false
});

const invoker = new CommandInvoker(store);

function showNotice(kind, text) {
    ui.notice.className = 'notice notice-' + kind;
    ui.notice.textContent = text;
    ui.notice.hidden = false;
}

function showSchemaError(message) {
    ui.schemaError.textContent = message;
    ui.schemaError.hidden = false;
}

function openCustomPanel() {
    ui.customPanel.hidden = false;
    ui.schemaError.hidden = true;
    if (!ui.schemaText.value.trim()) {
        ui.schemaText.value = '1:login:2\n2:show:2\n2:logout:1\n';
    }
    ui.schemaText.focus();
}

function closeCustomPanel() {
    ui.customPanel.hidden = true;
    ui.schemaError.hidden = true;
}

function readSchemaFile(file) {
    if (!file) {
        return;
    }
    if (file.size > 128 * 1024) {
        showSchemaError('файл больше 128 КБ');
        return;
    }
    file.arrayBuffer().then(function (buffer) {
        let text;
        try {
            text = new TextDecoder('utf-8', { fatal: true }).decode(buffer);
        } catch (error) {
            text = new TextDecoder('windows-1251').decode(buffer);
        }
        ui.schemaText.value = text.replace(/\r\n/g, '\n');
        store.update({ schemaFileName: file.name });
        ui.schemaFileName.textContent = file.name;
        ui.schemaError.hidden = true;
    }).catch(function () {
        showSchemaError('не удалось прочитать файл');
    });
}

async function createProcess() {
    if (store.getState().busy) {
        return;
    }
    const result = await invoker.run(new CreateProcessCommand(store));
    if (!result.ok || !result.data.process) {
        showNotice('error', (result.data && result.data.error) || 'не удалось создать процесс');
        return;
    }
    const process = result.data.process;
    showNotice('ok', 'Создан процесс ' + process.id + ' по схеме v'
        + process.schemaVersion + ' (' + process.schemaName + ')');
}

async function sendEvent(rawEvent) {
    const current = store.getState();
    if (current.busy || !current.process) {
        return;
    }
    const event = (rawEvent || '').trim();
    if (!event) {
        showNotice('error', 'Введите событие — пустое отправить нельзя');
        ui.input.focus();
        return;
    }

    const result = await invoker.run(new SendEventCommand(store, current.process.id, event));
    ui.input.value = '';
    ui.input.focus();

    const step = result.data || {};
    if (result.ok && step.accepted) {
        showNotice('ok', 'Событие «' + step.event + '» принято: ' + step.from + ' → ' + step.to
            + '. Страница обновлена по данным сервера.');
    } else {
        showNotice('error', step.error || 'событие отклонено сервером');
    }
}

async function reloadSchema() {
    if (store.getState().busy) {
        return;
    }
    const result = await invoker.run(new ReloadSchemaCommand('schema-v2.txt'));
    if (!result.ok) {
        showNotice('error', (result.data && result.data.error) || 'не удалось перезагрузить схему');
        return;
    }

    const schema = result.data.schema;
    const process = store.getState().process;
    if (process) {
        showNotice('ok', 'Схема перезагружена: v' + schema.version + ' (' + schema.name
            + '). Процесс ' + process.id + ' остался на v' + process.schemaVersion
            + ' — новые процессы пойдут по новой схеме.');
    } else {
        showNotice('ok', 'Схема перезагружена: v' + schema.version);
    }
}

async function applyCustomSchema() {
    const current = store.getState();
    if (current.busy) {
        return;
    }
    const text = ui.schemaText.value;
    if (!text.trim()) {
        showSchemaError('Вставьте описание схемы или выберите файл');
        return;
    }

    const name = current.schemaFileName || 'моя-схема.txt';
    const result = await invoker.run(new ApplySchemaCommand(name, text));
    if (!result.ok) {
        showSchemaError((result.data && result.data.error) || 'не удалось загрузить схему');
        return;
    }

    const schema = result.data.schema;
    const process = store.getState().process;
    closeCustomPanel();

    let message = 'Загружена схема v' + schema.version + ' «' + schema.name
        + '»: состояний ' + schema.states.length;
    if (process && process.schemaVersion < schema.version) {
        message += '. Процесс ' + process.id + ' остался на v' + process.schemaVersion
            + ' — нажмите «Новый процесс», чтобы создать его по новой схеме.';
    }
    showNotice('ok', message);
}

async function refreshProcess() {
    const current = store.getState().process;
    if (!current) {
        return;
    }
    const result = await api.getProcess(current.id);
    const latest = store.getState().process;
    if (!latest || latest.id !== current.id) {
        return;
    }
    if (result.ok && result.data.process && result.data.process.id === current.id) {
        store.update({ process: result.data.process });
    }
}

let lastState = null;

function render(state) {
    ui.sendButton.disabled = state.busy;
    ui.btnNew.disabled = state.busy;
    ui.btnReload.disabled = state.busy;
    ui.btnCustom.disabled = state.busy;
    ui.btnApplySchema.disabled = state.busy;

    const process = state.process;

    if (!process) {
        ui.stateId.textContent = '—';
        ui.factSchema.textContent = '—';
        ui.factVersion.textContent = '—';
        ui.factSteps.textContent = '0';
        ui.events.innerHTML = '';
        ui.eventsEmpty.hidden = false;
        lastState = state;
        return;
    }

    const changed = lastState && lastState.process
        && lastState.process.state !== process.state;

    ui.stateId.textContent = process.state;
    if (changed) {
        ui.stateId.classList.remove('pulse');
        void ui.stateId.offsetWidth;
        ui.stateId.classList.add('pulse');
    }

    ui.factSchema.textContent = process.schemaName;
    ui.factVersion.textContent = 'v' + process.schemaVersion;
    ui.factSteps.textContent = String(process.steps);

    const events = process.events || {};
    const names = Object.keys(events);
    ui.events.innerHTML = '';
    ui.eventsEmpty.hidden = names.length > 0;

    names.forEach(function (name) {
        const item = document.createElement('li');

        const code = document.createElement('code');
        code.textContent = name;

        const arrow = document.createElement('span');
        arrow.className = 'arrow';
        arrow.textContent = '→';

        const target = document.createElement('span');
        target.className = 'target';
        target.textContent = events[name];

        const use = document.createElement('button');
        use.type = 'button';
        use.className = 'use';
        use.textContent = 'подставить';
        use.addEventListener('click', function () {
            ui.input.value = name;
            ui.input.focus();
        });

        item.appendChild(code);
        item.appendChild(arrow);
        item.appendChild(target);
        item.appendChild(use);
        ui.events.appendChild(item);
    });

    ui.history.innerHTML = '';
    ui.historyEmpty.hidden = state.history.length > 0;
    state.history.forEach(function (entry, index) {
        const item = document.createElement('li');

        const ev = document.createElement('span');
        ev.className = 'ev';
        ev.textContent = entry.event;

        const flow = document.createElement('span');
        flow.className = 'flow';
        flow.textContent = entry.from + ' → ' + entry.to;

        const idx = document.createElement('span');
        idx.className = 'idx';
        idx.textContent = '#' + (state.history.length - index);

        item.appendChild(ev);
        item.appendChild(flow);
        item.appendChild(idx);
        ui.history.appendChild(item);
    });

    lastState = state;
}

store.subscribe(render);

ui.form.addEventListener('submit', function (event) {
    event.preventDefault();
    sendEvent(ui.input.value);
});

ui.btnNew.addEventListener('click', createProcess);
ui.btnReload.addEventListener('click', reloadSchema);

ui.btnCustom.addEventListener('click', function () {
    if (ui.customPanel.hidden) {
        openCustomPanel();
    } else {
        closeCustomPanel();
    }
});
ui.btnCancelSchema.addEventListener('click', closeCustomPanel);
ui.btnApplySchema.addEventListener('click', applyCustomSchema);
ui.schemaFile.addEventListener('change', function () {
    readSchemaFile(ui.schemaFile.files[0]);
});
ui.schemaText.addEventListener('keydown', function (event) {
    if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
        event.preventDefault();
        applyCustomSchema();
    }
});

render(store.getState());
createProcess();
setInterval(refreshProcess, 5000);
