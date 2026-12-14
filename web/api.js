const JSON_HEADERS = { 'Content-Type': 'application/json' };

async function request(url, options) {
    try {
        const response = await fetch(url, options || {});
        const text = await response.text();
        let data = {};
        if (text) {
            try {
                data = JSON.parse(text);
            } catch (error) {
                data = { error: text };
            }
        }
        return { ok: response.ok, status: response.status, data };
    } catch (error) {
        return { ok: false, status: 0, data: { error: 'сервер недоступен: ' + error.message } };
    }
}

/**
 * Фасад над HTTP-API исполнителя.
 * Скрывает от остального кода fetch, JSON, кодирование id и нормализацию ошибок:
 * наружу отдаются готовые { ok, status, data }.
 */
export const api = {
    createProcess() {
        return request('/api/processes', { method: 'POST' });
    },

    getProcess(id) {
        return request('/api/processes/' + encodeURIComponent(id));
    },

    sendEvent(id, event) {
        return request('/api/processes/' + encodeURIComponent(id) + '/events', {
            method: 'POST',
            headers: JSON_HEADERS,
            body: JSON.stringify({ event })
        });
    },

    getSchema() {
        return request('/api/schema');
    },

    reloadSchemaFile(path) {
        return request('/api/schema/reload', {
            method: 'POST',
            headers: JSON_HEADERS,
            body: JSON.stringify({ path })
        });
    },

    applySchema(name, text) {
        return request('/api/schema', {
            method: 'POST',
            headers: JSON_HEADERS,
            body: JSON.stringify({ name, text })
        });
    }
};
