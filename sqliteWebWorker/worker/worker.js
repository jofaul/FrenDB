// Web worker implementing the message protocol of androidx.sqlite's WebWorkerSQLiteDriver
// on top of SQLite WASM. Adapted from the Room web demo (Apache-2.0).
//
// Databases are stored in the Origin Private File System through the "opfs-sahpool" VFS,
// which (unlike the plain "opfs" VFS) needs no cross-origin isolation headers. If OPFS is
// unavailable (e.g. some private browsing modes) it falls back to an in-memory database.
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';

let sqlite3 = null;
let sahPool = null;

const databases = new Map(); // databaseId -> DB
const statements = new Map(); // statementId -> Stmt
let nextDatabaseId = 0;
let nextStatementId = 0;

function openDatabase(fileName) {
    if (sahPool) {
        return new sahPool.OpfsSAHPoolDb('/' + fileName.replace(/^\/+/, ''));
    }
    console.warn('FrenDB: OPFS unavailable, using an in-memory database');
    return new sqlite3.oo1.DB(':memory:');
}

function openRequest(id, requestData) {
    try {
        const newDatabaseId = nextDatabaseId++;
        databases.set(newDatabaseId, openDatabase(requestData.fileName));
        postMessage({ id: id, data: { databaseId: newDatabaseId } });
    } catch (error) {
        postMessage({ id: id, error: error.message });
    }
}

function prepareRequest(id, requestData) {
    try {
        const database = databases.get(requestData.databaseId);
        if (!database) {
            postMessage({ id: id, error: 'Invalid database ID: ' + requestData.databaseId });
            return;
        }
        const statement = database.prepare(requestData.sql);
        const newStatementId = nextStatementId++;
        statements.set(newStatementId, statement);
        const columnNames = [];
        for (let i = 0; i < statement.columnCount; i++) {
            columnNames.push(sqlite3.capi.sqlite3_column_name(statement, i));
        }
        postMessage({
            id: id,
            data: {
                statementId: newStatementId,
                parameterCount: sqlite3.capi.sqlite3_bind_parameter_count(statement),
                columnNames: columnNames,
            },
        });
    } catch (error) {
        postMessage({ id: id, error: error.message });
    }
}

function stepRequest(id, requestData) {
    const statement = statements.get(requestData.statementId);
    if (!statement) {
        postMessage({ id: id, error: 'Invalid statement ID: ' + requestData.statementId });
        return;
    }
    try {
        const resultData = { rows: [], columnTypes: [] };
        statement.reset();
        statement.clearBindings();
        for (let i = 0; i < requestData.bindings.length; i++) {
            statement.bind(i + 1, requestData.bindings[i]);
        }
        while (statement.step()) {
            if (!resultData.columnTypes.length) {
                for (let i = 0; i < statement.columnCount; i++) {
                    resultData.columnTypes.push(sqlite3.capi.sqlite3_column_type(statement, i));
                }
            }
            resultData.rows.push(statement.get([]));
        }
        postMessage({ id: id, data: resultData });
    } catch (error) {
        postMessage({ id: id, error: error.message });
    }
}

// One-way command: the driver expects no response.
function closeRequest(id, requestData) {
    if (requestData.statementId !== undefined && requestData.statementId !== null) {
        const statement = statements.get(requestData.statementId);
        if (statement) {
            try { statement.finalize(); } catch (error) { console.error(error); }
            statements.delete(requestData.statementId);
        }
    }
    if (requestData.databaseId !== undefined && requestData.databaseId !== null) {
        const database = databases.get(requestData.databaseId);
        if (database) {
            try { database.close(); } catch (error) { console.error(error); }
            databases.delete(requestData.databaseId);
        }
    }
}

const commandMap = {
    open: openRequest,
    prepare: prepareRequest,
    step: stepRequest,
    close: closeRequest,
};

function handleMessage(e) {
    const requestMsg = e.data;
    if (requestMsg == null || requestMsg.data == null) {
        postMessage({ id: requestMsg?.id, error: "Invalid request, missing 'data'." });
        return;
    }
    const command = requestMsg.data.cmd;
    const requestHandler = commandMap[command];
    if (requestHandler) {
        requestHandler(requestMsg.id, requestMsg.data);
    } else {
        postMessage({ id: requestMsg.id, error: "Invalid request, unknown command: '" + command + "'." });
    }
}

const messageQueue = [];
onmessage = (e) => {
    if (!sqlite3) {
        messageQueue.push(e);
    } else {
        handleMessage(e);
    }
};

sqlite3InitModule().then(async (instance) => {
    try {
        sahPool = await instance.installOpfsSAHPoolVfs({ name: 'frendb-sahpool' });
    } catch (error) {
        console.warn('FrenDB: could not install OPFS VFS:', error);
        sahPool = null;
    }
    sqlite3 = instance;
    while (messageQueue.length > 0) {
        handleMessage(messageQueue.shift());
    }
});
