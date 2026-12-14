/**
 * Хранилище состояния клиента с подписками (Наблюдатель).
 * Команды меняют состояние через update(), а представление подписано на изменения
 * и перерисовывается само — вручную render() после каждого запроса не вызывается.
 */
export function createStore(initialState) {
    let state = { ...initialState };
    const listeners = new Set();

    return {
        getState() {
            return state;
        },

        subscribe(listener) {
            listeners.add(listener);
            return function unsubscribe() {
                listeners.delete(listener);
            };
        },

        update(patch) {
            state = { ...state, ...patch };
            for (const listener of listeners) {
                listener(state);
            }
        }
    };
}
