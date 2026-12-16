import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthError } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { safeReturnUrl } from '../login/login';

function sameAsPassword(control: AbstractControl): ValidationErrors | null {
  const password = control.parent?.get('password')?.value;
  return control.value && control.value !== password ? { mismatch: true } : null;
}

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './register.html',
  styleUrl: './auth-page.scss',
})
export class Register {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly error = signal<string | null>(null);
  protected readonly sending = signal(false);
  protected readonly returnUrl = safeReturnUrl(this.route.snapshot.queryParamMap.get('retour'));

  protected readonly form = inject(FormBuilder).nonNullable.group({
    fullName: ['', [Validators.required, Validators.maxLength(100)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(150)]],
    password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(72), Validators.pattern(/^(?=.*\p{L})(?=.*\d).+$/u)]],
    confirm: ['', [Validators.required, sameAsPassword]],
  });

  protected submit(): void {
    this.form.controls.confirm.updateValueAndValidity();
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { fullName, email, password } = this.form.getRawValue();
    this.sending.set(true);
    this.error.set(null);
    this.auth.register({ fullName, email, password }).subscribe({
      next: () => this.router.navigateByUrl(this.returnUrl),
      error: (err: unknown) => {
        this.sending.set(false);
        this.error.set(err instanceof AuthError ? err.message : 'Création du compte impossible pour le moment. Réessayez.');
      },
    });
  }
}
