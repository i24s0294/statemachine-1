(function () {
    'use strict';

    var ui = {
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

    var state = {
        process: null,
        serverSchema: null,
        history: [],
        schemaFileName: '',
        busy: false
    };

    function request(url, options) {
        return fetch(url, options || {}).then(function (response) {
            return response.text().then(function (text) {
                var data = {};
                if (text) {
                    try {
                        data = JSON.parse(text);
                    } catch (e) {
                        data = { error: text };
                    }
                }
                return { ok: response.ok, status: response.status, data: data };
            });
        }).catch(function (error) {
            return { ok: false, status: 0, data: { error: 'сервер недоступен: ' + error.message } };
        });
    }

    function showNotice(kind, text) {
        ui.notice.className = 'notice notice-' + kind;
        ui.notice.textContent = text;
        ui.notice.hidden = false;
    }

    function hideNotice() {
        ui.notice.hidden = true;
    }

    function setBusy(busy) {
        state.busy = busy;
        ui.sendButton.disabled = busy;
        ui.btnNew.disabled = busy;
        ui.btnReload.disabled = busy;
        ui.btnCustom.disabled = busy;
        ui.btnApplySchema.disabled = busy;
    }

    function createProcess() {
        if (state.busy) {
            return;
        }
        setBusy(true);
        request('/api/processes', { method: 'POST' }).then(function (result) {
            setBusy(false);
            if (!result.ok || !result.data.process) {
                showNotice('error', result.data.error || 'не удалось создать процесс');
                return;
            }
            state.process = result.data.process;
            state.history = [];
            render(true);
            showNotice('ok', 'Создан процесс ' + state.process.id + ' по схеме v'
                + state.process.schemaVersion + ' (' + state.process.schemaName + ')');
        });
    }

    function refreshProcess() {
        if (!state.process) {
            return Promise.resolve();
        }
        var id = state.process.id;
        return request('/api/processes/' + encodeURIComponent(id)).then(function (result) {
            if (!state.process || state.process.id !== id) {
                return;
            }
            if (result.ok && result.data.process && result.data.process.id === id) {
                var changed = result.data.process.state !== state.process.state;
                state.process = result.data.process;
                render(changed);
            }
        });
    }

    function sendEvent(rawEvent) {
        if (state.busy || !state.process) {
            return;
        }
        var event = (rawEvent || '').trim();
        if (!event) {
            showNotice('error', 'Введите событие — пустое отправить нельзя');
            ui.input.focus();
            return;
        }

        setBusy(true);
        request('/api/processes/' + encodeURIComponent(state.process.id) + '/events', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ event: event })
        }).then(function (result) {
            setBusy(false);
            var step = result.data || {};
            if (step.process) {
                state.process = step.process;
            }
            ui.input.value = '';

            if (result.ok && step.accepted) {
                state.history.unshift({
                    event: step.event,
                    from: step.from,
                    to: step.to
                });
                render(true);
                showNotice('ok', 'Событие «' + step.event + '» принято: ' + step.from + ' → ' + step.to
                    + '. Страница обновлена по данным сервера.');
            } else {
                render(false);
                showNotice('error', step.error || 'событие отклонено сервером');
            }
            ui.input.focus();
        });
    }

    function reloadSchema() {
        if (state.busy) {
            return;
        }
        setBusy(true);
        request('/api/schema/reload', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ path: 'schema-v2.txt' })
        }).then(function (result) {
            setBusy(false);
            if (!result.ok) {
                showNotice('error', result.data.error || 'не удалось перезагрузить схему');
                return;
            }
            state.serverSchema = result.data.schema;
            render(false);
            if (state.process) {
                showNotice('ok', 'Схема перезагружена: v' + state.serverSchema.version
                    + ' (' + state.serverSchema.name + '). Процесс ' + state.process.id
                    + ' остался на v' + state.process.schemaVersion + ' — новые процессы пойдут по новой схеме.');
            } else {
                showNotice('ok', 'Схема перезагружена: v' + state.serverSchema.version);
            }
        });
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

    function showSchemaError(message) {
        ui.schemaError.textContent = message;
        ui.schemaError.hidden = false;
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
            var text;
            try {
                text = new TextDecoder('utf-8', { fatal: true }).decode(buffer);
            } catch (error) {
                text = new TextDecoder('windows-1251').decode(buffer);
            }
            ui.schemaText.value = text.replace(/\r\n/g, '\n');
            state.schemaFileName = file.name;
            ui.schemaFileName.textContent = file.name;
            ui.schemaError.hidden = true;
        }).catch(function () {
            showSchemaError('не удалось прочитать файл');
        });
    }

    function applyCustomSchema() {
        if (state.busy) {
            return;
        }
        var text = ui.schemaText.value;
        if (!text.trim()) {
            showSchemaError('Вставьте описание схемы или выберите файл');
            return;
        }

        setBusy(true);
        request('/api/schema', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ name: state.schemaFileName || 'моя-схема.txt', text: text })
        }).then(function (result) {
            setBusy(false);
            if (!result.ok) {
                showSchemaError(result.data.error || 'не удалось загрузить схему');
                return;
            }

            state.serverSchema = result.data.schema;
            closeCustomPanel();
            render(false);

            var message = 'Загружена схема v' + state.serverSchema.version + ' «'
                + state.serverSchema.name + '»: состояний ' + state.serverSchema.states.length;
            if (state.process && state.process.schemaVersion < state.serverSchema.version) {
                message += '. Процесс ' + state.process.id + ' остался на v'
                    + state.process.schemaVersion + ' — нажмите «Новый процесс», чтобы создать его по новой схеме.';
            }
            showNotice('ok', message);
        });
    }

    function render(animate) {
        var process = state.process;

        if (!process) {
            ui.stateId.textContent = '—';
            ui.factSchema.textContent = '—';
            ui.factVersion.textContent = '—';
            ui.factSteps.textContent = '0';
            ui.events.innerHTML = '';
            ui.eventsEmpty.hidden = false;
            return;
        }

        var previous = ui.stateId.textContent;
        ui.stateId.textContent = process.state;
        if (animate || previous !== process.state) {
            ui.stateId.classList.remove('pulse');
            void ui.stateId.offsetWidth;
            ui.stateId.classList.add('pulse');
        }

        ui.factSchema.textContent = process.schemaName;
        ui.factVersion.textContent = 'v' + process.schemaVersion;
        ui.factSteps.textContent = String(process.steps);

        var events = process.events || {};
        var names = Object.keys(events);
        ui.events.innerHTML = '';
        ui.eventsEmpty.hidden = names.length > 0;

        names.forEach(function (name) {
            var item = document.createElement('li');

            var code = document.createElement('code');
            code.textContent = name;

            var arrow = document.createElement('span');
            arrow.className = 'arrow';
            arrow.textContent = '→';

            var target = document.createElement('span');
            target.className = 'target';
            target.textContent = events[name];

            var use = document.createElement('button');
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
            var item = document.createElement('li');

            var ev = document.createElement('span');
            ev.className = 'ev';
            ev.textContent = entry.event;

            var flow = document.createElement('span');
            flow.className = 'flow';
            flow.textContent = entry.from + ' → ' + entry.to;

            var idx = document.createElement('span');
            idx.className = 'idx';
            idx.textContent = '#' + (state.history.length - index);

            item.appendChild(ev);
            item.appendChild(flow);
            item.appendChild(idx);
            ui.history.appendChild(item);
        });

    }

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

    createProcess();
    setInterval(function () {
        refreshProcess();
    }, 5000);
})();

