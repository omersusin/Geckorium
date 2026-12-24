package com.omersusin.geckorium.core

import kotlinx.coroutines.CancellationException

/**
 * The user pressed Cancel. It extends [CancellationException] on purpose: the
 * engine has many `catch (e: Exception)` blocks that turn a problem into a
 * warning and all of them already let a CancellationException pass.
 *
 * It must be caught inside the engine, which then restores the target.
 */
internal class TransferCancelled : CancellationException("Cancelled by the user")
