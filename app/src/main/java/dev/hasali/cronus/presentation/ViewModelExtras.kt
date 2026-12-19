package dev.hasali.cronus.presentation

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import dev.hasali.cronus.CronusApplication

fun CreationExtras.cronusApplication(): CronusApplication =
    checkNotNull(this[APPLICATION_KEY]) as CronusApplication
