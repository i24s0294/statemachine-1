import { api } from './api.js';

/**
 * Команды: каждое действие пользователя — объект с одним методом execute().
 * Вызывающий код (app.js) не знает, какие запросы и обновления состояния за этим стоят,
 * а исполнитель команд умеет одинаково оборачивать любую команду (busy, обработка ошибок).
 */
export class CreateProcessCommand {
    constructor(store) {
        this.store = store;
    }

    get label() {
        return 'создать процесс';
    }

    async execute() {
        const result = await api.createProcess();
        if (result.ok && result.data.process) {
            this.store.update({ process: result.data.process, history: [] });
        }
        return result;
    }
}

export class SendEventCommand {
    constructor(store, processId, event) {
        this.store = store;
        this.processId = processId;
        this.event = event;
    }

    get label() {
        return 'событие «' + this.event + '»';
    }

    async execute() {
        const result = await api.sendEvent(this.processId, this.event);
        const step = result.data || {};

        if (step.process) {
            const history = result.ok && step.accepted
                ? [{ event: step.event, from: step.from, to: step.to }, ...this.store.getState().history]
                : this.store.getState().history;
            this.store.update({ process: step.process, history });
        }

        return result;
    }
}

export class ReloadSchemaCommand {
    constructor(path) {
        this.path = path;
    }

    get label() {
        return 'перезагрузить схему ' + this.path;
    }

    execute() {
        return api.reloadSchemaFile(this.path);
    }
}

export class ApplySchemaCommand {
    constructor(name, text) {
        this.name = name;
        this.text = text;
    }

    get label() {
        return 'загрузить схему ' + this.name;
    }

    execute() {
        return api.applySchema(this.name, this.text);
    }
}

/** Исполнитель команд: единая точка, где выставляется busy и снимается после выполнения. */
export class CommandInvoker {
    constructor(store) {
        this.store = store;
    }

    async run(command) {
        this.store.update({ busy: true });
        try {
            return await command.execute();
        } finally {
            this.store.update({ busy: false });
        }
    }
}
