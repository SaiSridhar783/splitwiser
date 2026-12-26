#ifndef SPLITWISE_CORE_H
#define SPLITWISE_CORE_H

#ifdef __cplusplus
extern "C" {
#endif

/*
 * C ABI for the Splitwise Clone pure-Rust domain engine (`libsplitwise_core`).
 *
 * Ownership & memory safety:
 * - Functions returning `char *` allocate a NUL-terminated UTF-8 string on the
 *   Rust heap. Release every non-NULL return pointer exactly once by passing
 *   it to `splitwise_free_string`.
 * - Never pass a returned pointer to `free()`, `delete`, or any other allocator.
 * - All entrypoints catch Rust panics across the FFI boundary and validate NULL
 *   pointers and UTF-8 inputs.
 *
 * JSON response envelope returned by `splitwise_execute_json`:
 *   Success: {"ok":true,"data":<json|null>,"error":null}
 *   Error:   {"ok":false,"data":null,"error":{"code":"<code>","message":"<msg>"}}
 */

/*
 * Execute a JSON command against the Splitwise persistence store rooted at
 * `data_dir`.
 *
 * Parameters:
 * - `data_dir`: NUL-terminated UTF-8 directory path where engine data is stored.
 * - `request_json`: NUL-terminated UTF-8 JSON command object with `cmd` and
 *   optional `payload`.
 *
 * Returns:
 * - Newly allocated NUL-terminated UTF-8 JSON response envelope. NULL is
 *   returned only in unrecoverable allocation/NUL-encoding failure cases.
 * - Caller must free the returned pointer with `splitwise_free_string`.
 */
char *splitwise_execute_json(const char *data_dir, const char *request_json);

/*
 * Return the engine semantic version string (e.g. "1.0.0").
 *
 * Returns:
 * - Newly allocated NUL-terminated UTF-8 string, or NULL on unrecoverable
 *   allocation failure.
 * - Caller must free the returned pointer with `splitwise_free_string`.
 */
char *splitwise_get_engine_version(void);

/*
 * Free a string previously returned by `splitwise_execute_json` or
 * `splitwise_get_engine_version`. Passing NULL is a safe no-op.
 */
void splitwise_free_string(char *ptr);

#ifdef __cplusplus
} /* extern "C" */
#endif

#endif /* SPLITWISE_CORE_H */
