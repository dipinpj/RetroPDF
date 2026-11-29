package org.example.project.pdf

import org.koin.dsl.module

internal val splitModule = module {
    single { ValidateSplitSelection(maxOutputs = 30) }
}
