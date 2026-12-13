package org.gzook.ohanyan.ui

import retrofit2.HttpException
import org.gzook.ohanyan.data.DuplicateChildException
import org.gzook.ohanyan.data.MissingTokenException
import java.io.IOException

/** A failure as the UI reports it; turned into text by [Str.message] at render time. */
sealed interface AppError {
    data object WrongCredentials : AppError
    data object FillAll : AppError
    data object Duplicate : AppError
    data object NoNetwork : AppError
    data object NoToken : AppError
    data object Unknown : AppError
    data class Server(val code: Int) : AppError
    data class Http(val code: Int) : AppError
}

fun Throwable.toAppError(): AppError = when (this) {
    is HttpException -> when (code()) {
        401 -> AppError.WrongCredentials
        422 -> AppError.FillAll
        in 500..599 -> AppError.Server(code())
        else -> AppError.Http(code())
    }
    is DuplicateChildException -> AppError.Duplicate
    is MissingTokenException -> AppError.NoToken
    is IOException -> AppError.NoNetwork
    else -> AppError.Unknown
}
